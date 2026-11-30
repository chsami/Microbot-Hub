"""Attack submission tracking. Animation confirms an attempt, never damage."""
from combat_rules import barrage_ready, can_attack_from_position, weapon_style,weapon_reach
from tick_scheduler import remaining_ticks,food_recovery_tick,normal_ready_tick,confirmed_food_attack_tick

def interval(data):
    return max(1.2,min(4.8,float(data.get('attack_interval_ms',2400))/1000))


def recent_attack(data,now):
    stamp=data.get('attack_animation_ms',0)/1000
    return stamp if (stamp>0 and data.get('attack_animation_target')==data.get('name')
                     and 0<=now-stamp<=5) else 0


def record_food_recovery(data,state,item,now):
    delay=1.2 if str(item.get('name','')).lower()=='cooked karambwan' else 1.8
    # Keep a short input recovery gate, not a synthetic accumulated server
    # cooldown. Observed attack animations remain the weapon timing authority.
    state['food_attack_ready_at']=now+delay
    ready_tick=food_recovery_tick(data,item)
    if ready_tick is not None:
        state['food_ready_tick']=ready_tick
        state['food_tick_submission_base']=max(normal_ready_tick(data),state.get('food_attack_ready_tick',0))
        # Conservative provisional gate until inventory corroborates consumption.
        state['food_attack_ready_tick']=ready_tick
    return state['food_attack_ready_at']


def confirm_food_recovery(data,state,item,submitted):
    """Anchor recovery to a corroborated eating event, never accumulate estimates."""
    observed=data.get('last_animation_ms',0)/1000
    if data.get('tick_scheduler_version')==1 and 'food_tick_submission_base' in state:
        tick=data['game_tick']
        # The inventory refresh can follow the animation by a client frame.
        if data.get('last_animation_id')==829 and submitted<=observed<=submitted+1.5:
            offset=min(0,max(-2,int((data.get('last_animation_ms',0)-data.get('game_tick_ms',data.get('last_animation_ms',0)))//600)))
            tick+=offset
        base=state.pop('food_tick_submission_base')
        state['food_attack_ready_tick']=confirmed_food_attack_tick(base,tick,item)
        state['food_ready_tick']=tick+(2 if str(item.get('name','')).lower()=='cooked karambwan' else 3)
        state['food_attack_anchor_tick']=tick
        state['food_attack_anchor_ms']=max(submitted*1000,observed*1000 if data.get('last_animation_id')==829 and submitted<=observed<=submitted+1.5 else submitted*1000)
        return state.get('food_attack_ready_at',submitted)
    if data.get('last_animation_id')==829 and submitted<=observed<=submitted+1.5:
        return record_food_recovery(data,state,item,observed)
    return state.get('food_attack_ready_at',submitted)


def clear_food_recovery_after_attack(data,state):
    """A late report of a pre-food attack cannot clear a newer food deadline."""
    if state.get('pending_food'):return False
    anchor=state.get('food_attack_anchor_tick')
    if anchor is not None:
        tick=data.get('attack_animation_tick',-1)
        if (type(tick) is not int or tick<anchor
                or data.get('attack_animation_ms',0)<state.get('food_attack_anchor_ms',0)):
            return False
    state.pop('food_attack_ready_tick',None)
    state.pop('food_attack_anchor_tick',None)
    state.pop('food_attack_anchor_ms',None)
    return True


def attack_snapshot(data):
    fields=('tick_scheduler_version','game_tick','game_tick_ms','attack_animation_tick','food_ready_tick','food_attack_ready_tick','potion_ready_tick','phase','name','valid','target_available','weapon_name','enemy_distance','self_freeze_ticks',
            'enemy_freeze_estimated_ticks','interacting_name','my_hp','my_prayer','enemy_prayer','menu_open',
            'widget_selected','ice_barrage_selected','selected_spell','spec_enabled','spec_energy',
            'attack_animation_ms','attack_animation_target','attack_interval_ms','equipped_attack_interval_ms','attack_timing_version','food_attack_ready_ms','local_animation_id',
            'last_animation_id','last_animation_ms','last_animation_target','self_tile','enemy_tile','x','y',
            'timestamp_ms','control_observed_ms','enemy_weapon_name','enemy_weapon_id','enemy_style',
            'enemy_animation_id','enemy_attack_style','enemy_attack_animation','enemy_attack_tick','enemy_attack_age_ticks','protection_choice','protection_hold_active','enemy_cast_evidence_animation','enemy_cast_evidence_active','enemy_staff_melee_animation','enemy_staff_melee_ms',
            'player_query_version','menu_action_evidence_version','locked_opponent','target_player_index','player_menu_actions','nearby_players','enemy_health_ratio','enemy_health_scale','enemy_line_of_sight','enemy_melee_reachable','enemy_mobile','combat_feedback')
    snapshot={key:data.get(key) for key in fields}
    snapshot['magic_level']=data.get('skills',{}).get('magic',{}).get('boosted')
    return snapshot


class AttackTiming:
    def __init__(self):
        self.pending=None
        self.submitted=0
        self.observed=0
        self.unconfirmed=0
        self.cancelled=0
        self.last_diagnostic=None

    def submit(self,data,now,last_food=0):
        self.submitted+=1
        self.last_diagnostic=None
        attack=recent_attack(data,now)
        remaining=max(0,interval(data)-(now-attack)) if attack else 0
        food=max(0,data['food_attack_ready_ms']/1000-now) if 'food_attack_ready_ms' in data else max(0,1.8-(now-last_food))
        if data.get('tick_scheduler_version')==1:
            remaining=(remaining_ticks(data) or 0)*0.6
            food=0  # Tick deadline already includes confirmed food recovery.
        # Permit short normal pathing, but never wait indefinitely for an animation.
        weapon=dict(name=data.get('weapon_name',''))
        approach=min(1.2,max(0,data.get('enemy_distance',1)-1)*0.6) if weapon_style(weapon)=='MELEE' else 0
        if data.get('enemy_distance')==0 and data.get('self_freeze_ticks',0)<=0:
            approach=max(approach,0.6)  # Normal pathing needs a step out before a same-tile hit.
        self.pending=dict(target=data.get('name'),baseline=data.get('attack_animation_ms',0),weapon=weapon,
                          submitted=now,deadline=now+max(remaining,food)+approach+1.0,
                          start=attack_snapshot(data),events=[],approach_limit=now+4.0,
                          approach_tile=data.get('self_tile'),approach_distance=data.get('enemy_distance',99),
                          approach_los=data.get('enemy_line_of_sight'),approach_extensions=0)

    def observe(self,data,now):
        pending=self.pending
        if not pending: return None
        event={key:data.get(key) for key in ('weapon_name','interacting_name','self_freeze_ticks','last_animation_id',
                                            'last_animation_ms','last_animation_target','menu_open','widget_selected')}
        if not pending.get('events') or pending['events'][-1].get('state')!=event:
            pending.setdefault('events',[]).append(dict(elapsed_ms=round((now-pending['submitted'])*1000),state=event))
            pending['events']=pending['events'][-24:]
        feedback=data.get('combat_feedback') or {}
        if (feedback.get('target')==pending['target'] and feedback.get('kind')=='target_busy'
                and feedback.get('tick',-1)>=(pending.get('start',{}).get('game_tick') or 0)
                and 0<=feedback.get('age_ticks',999)<=3):
            self.diagnose(pending,data,now,'Game rejected target: already fighting someone else')
            self.pending=None;self.cancelled+=1;return 'cancelled'
        if data.get('phase')!='COMBAT' or data.get('name')!=pending['target'] or data.get('valid') is not True:
            self.diagnose(pending,data,now,'Target, phase or visibility changed')
            self.pending=None
            self.cancelled+=1
            return 'cancelled'
        if (data.get('attack_animation_target')==pending['target']
                and data.get('attack_animation_ms',0)>pending['baseline']
                and data.get('attack_animation_ms',0)/1000>=pending['submitted']-0.1):
            self.pending=None
            self.observed+=1
            return 'observed'
        if (data.get('last_animation_id')==829
                and data.get('last_animation_ms',0)/1000>=pending['submitted']
                and data.get('last_animation_ms',0)>(pending.get('start',{}).get('last_animation_ms') or 0)):
            self.diagnose(pending,data,now,'Eating interrupted submitted attack; recovering without timeout')
            self.pending=None
            self.cancelled+=1
            return 'cancelled'
        if weapon_style(pending.get('weapon',{}))=='MAGIC' and not barrage_ready(data):
            self.diagnose(pending,data,now,'Magic below Ice Barrage requirement')
            self.pending=None;self.cancelled+=1
            return 'cancelled'
        if not can_attack_from_position(data,pending.get('weapon',{})):
            self.diagnose(pending,data,now,'Frozen target has no line of sight' if data.get('enemy_line_of_sight') is False else 'Freeze made weapon unreachable')
            self.pending=None
            self.cancelled+=1
            return 'cancelled'
        # A submitted actor click can legitimately path into ranged/magic reach.
        # Extend only on observed local movement that closes distance or restores
        # LoS while still interacting with the same target. Standing still,
        # movement away, or a frozen player cannot refresh the bounded wait.
        tile=data.get('self_tile');previous=pending.get('approach_tile')
        old_distance=pending.get('approach_distance',99);distance=data.get('enemy_distance',99)
        if (data.get('self_freeze_ticks',0)==0 and data.get('interacting_name')==pending['target']
                and isinstance(tile,dict) and isinstance(previous,dict) and tile!=previous
                and (old_distance>weapon_reach(pending['weapon']) or pending.get('approach_los') is False)
                and (distance<old_distance or (pending.get('approach_los') is False and data.get('enemy_line_of_sight') is True))
                and now<pending.get('approach_limit',pending['deadline'])):
            limit=pending['approach_limit']
            extended=min(limit,now+1.0)
            if extended>pending['deadline']:
                pending['deadline']=extended;pending['approach_extensions']+=1
        pending['approach_tile']=tile;pending['approach_distance']=distance;pending['approach_los']=data.get('enemy_line_of_sight')
        if now>=pending['deadline']:
            reason='No tracked attack animation before deadline'
            if data.get('weapon_name')!=pending.get('start',{}).get('weapon_name'):
                reason='Weapon changed during confirmation wait'
            elif data.get('widget_selected') or data.get('ice_barrage_selected'):
                reason='Spell or widget still selected at timeout'
            elif data.get('interacting_name')!=pending['target']:
                reason='No matching target interaction at timeout'
            elif data.get('last_animation_ms',0)/1000>=pending['submitted']:
                reason='Animation event observed; attack classification needs review'
            if reason=='Animation event observed; attack classification needs review':
                raw=[event.get('state',{}).get('last_animation_id') for event in pending.get('events',[])]
                raw.append(data.get('last_animation_id'))
                # Installed gameval shield defence, whip defend, and parry defend; idle is -1.
                if any(value in (415,416,420,421,424,1156,1659,4177,7055,7056) for value in raw) and all(value in (None,-1,415,416,420,421,424,1156,1659,4177,7055,7056) for value in raw):
                    reason='Only idle/defensive animations observed; attack unconfirmed'
            if data.get('last_animation_id')==829 and data.get('last_animation_ms',0)/1000>=pending['submitted']:
                reason='Healing occurred during attack confirmation wait'
            self.diagnose(pending,data,now,reason)
            self.pending=None
            self.unconfirmed+=1
            return 'unconfirmed'
        return None

    def diagnose(self,pending,data,now,reason):
        self.last_diagnostic=dict(reason=reason,target=pending['target'],submitted_at=pending['submitted'],
                                  waited_ms=round((now-pending['submitted'])*1000),
                                  budget_ms=round((pending['deadline']-pending['submitted'])*1000),
                                  start=pending.get('start',{}),end=attack_snapshot(data),events=pending.get('events',[]),
                                  approach_extensions=pending.get('approach_extensions',0),
                                  note='Evidence only: raw animations and interaction do not prove attack or damage.')

    def due(self,data,now,last_food=0):
        if self.pending: return False
        ticks=remaining_ticks(data)
        if ticks is not None:return ticks==0
        if 'food_attack_ready_ms' in data:
            if now<data['food_attack_ready_ms']/1000:return False
        elif now-last_food<1.8:return False
        attack=recent_attack(data,now)
        return not attack or now-attack>=interval(data)-0.12
