"""Experimental nearby cover cycle. Freeze is estimated; no hit is inferred."""
from combat_rules import weapon_style,weapon_reach,usable_weapon
import math
from tick_scheduler import remaining_ticks as attack_remaining_ticks
from healing_rules import healing_needed
from live_inventory import choose_food
from potion_rules import choose_brew

def remaining_ticks(data):
    """Match the native movement budget; food must not invent weapon recovery."""
    tick=data.get('game_tick');attack=data.get('attack_animation_tick')
    if type(tick) is not int or type(attack) is not int or attack<0 or attack>tick:return 0
    return max(0,attack+math.ceil(data.get('attack_interval_ms',2400)/600)-tick)

SEARCH_RADIUS=8

def travel_ticks(data,path):return math.ceil(len(path)/(2 if data.get('los_run_enabled') is True else 1))
def approach_fits(data,path,style):
    return 0<len(path)<=SEARCH_RADIUS and remaining_ticks(data)>=max(4,travel_ticks(data,path)+3)  # approach + hide + two-tick return/preparation
def approach_destination(data,pair):
    path=pair['approach']+[pair['cover']]
    return path[min(len(path),2 if data.get('los_run_enabled') is True else 1)-1]

KEYS=('world_x','world_y','plane')
def same(a,b):return isinstance(a,dict) and isinstance(b,dict) and all(a.get(k)==b.get(k) for k in KEYS)
def distance(a,b):return max(abs(a['world_x']-b['world_x']),abs(a['world_y']-b['world_y']))

def pair_for(data,plan):
    return next((p for p in data.get('los_cover_pairs',[]) if same(p.get('attack'),plan['attack']) and same(p.get('cover'),plan['cover'])),None)

def attack_view(data,plan):
    """Plan equipment for the validated exposed tile without pretending we moved."""
    view=dict(data,self_tile=plan['attack'],enemy_distance=distance(plan['attack'],data['enemy_tile']),enemy_line_of_sight=True)
    adjacent=(abs(plan['attack']['world_x']-data['enemy_tile']['world_x'])+abs(plan['attack']['world_y']-data['enemy_tile']['world_y'])==1)
    view['enemy_melee_reachable']=adjacent
    for key in ('inventory','equipment'):
        view[key]=[i for i in data.get(key,[]) if i.get('equip_slot')!=3 or
                   (weapon_style(i) in ('RANGED','MAGIC','MELEE') and weapon_reach(i)>=view['enemy_distance']
                    and (weapon_style(i)!='MELEE' or weapon_reach(i)>1 or adjacent))]
    return view


def eligible(data):
    return (data.get('los_cover_version')==3 and data.get('tick_scheduler_version')==1
            and data.get('phase')=='COMBAT' and data.get('valid') is True
            and data.get('target_available') is not False and data.get('my_hp',0)>0
            and data.get('self_freeze_ticks',1)==0 and not data.get('spec_enabled')
            and isinstance(data.get('self_tile'),dict) and isinstance(data.get('enemy_tile'),dict))

def new_plan(data):
    if not eligible(data):return None
    weapon=next((i for i in data.get('equipment',[]) if i.get('equip_slot')==3),None)
    style=weapon_style(weapon or {})
    if style not in ('RANGED','MAGIC','MELEE') or not usable_weapon(data,weapon):return None
    remaining=remaining_ticks(data);expose=2
    if (remaining is None or data.get('enemy_freeze_estimated_ticks',0)<max(8,remaining+3)
            or data.get('attack_animation_target')!=data.get('name') or data.get('attack_animation_ms',0)<=0):return None
    candidates=[]
    for pair in data.get('los_cover_pairs',[]):
        path=pair.get('approach',[])
        if (distance(pair['attack'],data['enemy_tile'])>weapon_reach(weapon)
                or distance(pair['cover'],data['enemy_tile'])==0):continue
        if same(data['self_tile'],pair['attack']):
            if remaining>=max(4,expose+1):candidates.append(pair)
        elif approach_fits(data,path,style) and same(path[-1],pair['attack']):
            candidates.append(pair)
    if not candidates:return None
    pair=min(candidates,key=lambda p:(0 if same(data['self_tile'],p['attack']) else len(p.get('approach',[])), -distance(p['cover'],data['enemy_tile'])))
    return dict(target=data['name'],enemy=dict(data['enemy_tile']),attack=dict(pair['attack']),cover=dict(pair['cover']),
                weapon_id=weapon['id'],style=style,expose_ticks=expose,last_hidden_attack=0,pending=None)


def start_reason(data):
    if data.get('los_cover_version')!=3:return 'updated cover plugin required'
    if data.get('self_freeze_ticks',0)>0:return 'self frozen; cannot walk'
    if data.get('enemy_freeze_estimated_ticks',0)<8:return 'waiting for enough opponent freeze time'
    if not data.get('los_cover_pairs'):return data.get('los_cover_status','no nearby projectile cover')
    return 'route outside weapon reach or insufficient recovery time'

def decision(data,plan):
    if (not eligible(data) or data.get('name')!=plan['target'] or not same(data.get('enemy_tile'),plan['enemy'])
            or data.get('enemy_freeze_estimated_ticks',0)<3):
        return 'release','target, freeze, protection or local state changed'
    equipped=next((i for i in data.get('equipment',[]) if i.get('equip_slot')==3),None)
    if equipped is None:return 'release','no equipped weapon'
    if equipped.get('id')!=plan['weapon_id']:
        style=weapon_style(equipped)
        if (style not in ('RANGED','MAGIC','MELEE') or not usable_weapon(data,equipped)
                or distance(plan['attack'],data['enemy_tile'])>weapon_reach(equipped)):
            return 'release','replacement weapon cannot use the cover attack tile'
        # Geometry belongs to the opponent/tiles, not the previous weapon.
        # Normal counter-style preparation must not discard a usable cover edge.
        plan.update(weapon_id=equipped['id'],style=style,expose_ticks=2)
    if pair_for(data,plan) is None:return 'release','reversible cover pair disappeared'
    pending=plan.get('pending')
    if pending:
        if same(data['self_tile'],pending['destination']):plan['pending']=None
        elif data['game_tick']-pending['tick']>=3:return 'release','movement not confirmed within three ticks'
        else:return 'hold','waiting for movement confirmation'
    remaining=remaining_ticks(data)
    if same(data['self_tile'],plan['cover']):
        if data.get('enemy_line_of_sight') is True:
            return 'release','cover tile reached but opponent still has line of sight'
        if data.get('enemy_freeze_estimated_ticks',0)<=3:
            return 'expose','freeze ending; return before frozen target anchor expires'
        if data.get('cover_food_pending'):
            return 'hold','confirming food while behind cover'
        if healing_needed(data):
            ready=0
            if choose_food(data.get('inventory',[])) is not None:ready=data.get('food_ready_tick',0)
            elif choose_brew(data) is not None:ready=data.get('potion_ready_tick',0)
            wait=max(0,ready-data['game_tick'])
            if 0<wait<data.get('enemy_freeze_estimated_ticks',0)-2:
                return 'hold','waiting to heal behind cover, before stepping out'
        # Food can delay the next real attack beyond the weapon recovery.
        # It may extend time behind cover, but never the budget to enter cover.
        attack_remaining=attack_remaining_ticks(data)
        ready_in=max(remaining,attack_remaining if attack_remaining is not None else remaining)
        return ('expose','return to attack tile before launch') if ready_in<=plan['expose_ticks'] else ('hold','behind verified cover during attack/food recovery')
    if not same(data['self_tile'],plan['attack']):
        pair=pair_for(data,plan);path=pair.get('approach',[])
        if approach_fits(data,path,plan['style']) and same(path[-1],plan['attack']):
            return 'approach','move one step toward nearby cover during recovery'
        return 'release','cover approach no longer fits next attack window'
    if (data.get('attack_animation_ms',0)>plan['last_hidden_attack']
            and data.get('attack_animation_target')==plan['target']
            and remaining>=max(4,plan['expose_ticks']+1)
            and data.get('enemy_freeze_estimated_ticks',0)>=max(8,remaining+3)):
        return 'hide','observed attack; one-step cover during recovery'
    return 'attack','attack tile reached; normal tick engine owns launch'
