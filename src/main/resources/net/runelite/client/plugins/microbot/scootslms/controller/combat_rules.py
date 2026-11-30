"""Basic scripted style selection, independent of the frozen policy."""
from equipment_space import equipment_fits
def weapon_style(item):
    name = str(item.get('name', '')).lower()
    if 'claws' in name or name.startswith('dragon dagger') or name.startswith('granite maul'):
        return 'SPEC'
    if 'staff' in name or 'wand' in name:
        return 'MAGIC'
    if any(part in name for part in ('ballista', 'dark bow', 'crossbow', 'shortbow', 'longbow', 'crystal bow', 'bow of', 'blowpipe', 'knife', 'knives', 'dart', 'javelin')) and 'bolt' not in name:
        return 'RANGED'
    if any(part in name for part in ('macuahuitl', 'whip', 'abyssal tentacle', 'scimitar', 'sword', 'rapier', 'fang', 'blade of saeldor', 'lance', 'scythe', 'hasta', 'spear', 'dagger', 'mace', 'bludgeon', 'elder maul', 'voidwaker', 'halberd')):
        return 'MELEE'
    return None


def available_items(data):
    return [dict(item, equipped=True) for item in data.get('equipment', [])] + [dict(item, equipped=False) for item in data.get('inventory', [])]


def ammo_kind(weapon):
    name=str(weapon.get('name','')).lower()
    if 'karil' in name: return 'bolt rack'
    if 'crossbow' in name: return 'bolt'
    if any(x in name for x in ('crystal bow','bow of','blowpipe')): return None
    if 'bow' in name: return 'arrow'
    if 'ballista' in name: return 'javelin'
    return None


def weapon_reach(weapon):
    """Conservative normal ranges; magic here is manually selected Ice Barrage."""
    name=str(weapon.get('name','')).lower()
    style=weapon_style(weapon)
    if style=='MAGIC':return 10
    if style=='SPEC':
        profile=special_profile(weapon)
        return profile.get('reach',1) if profile else 1
    if style=='MELEE':return 2 if 'halberd' in name else 1
    if style=='RANGED':
        if 'ballista' in name:return 9
        if 'crossbow' in name:
            if any(part in name for part in ('karil','armadyl','zaryte','sunlight')):return 8
            if 'phoenix' in name:return 5
            return 7
        if any(part in name for part in ('dark bow','crystal bow','bow of')):return 10
        if 'longbow' in name:return 9
        if 'shortbow' in name:return 7
        if 'blowpipe' in name:return 5
        if 'dart' in name:return 3
        if 'knife' in name or 'knives' in name:return 4
        if 'javelin' in name:return 5
        return 4
    return 0


def can_attack_from_position(data,weapon):
    if data.get('self_freeze_ticks',0)<=0: return True
    if data.get('enemy_line_of_sight') is False:return False
    style=weapon_style(weapon)
    if style=='SPEC':
        profile=special_profile(weapon)
        style=profile['style'] if profile else 'MELEE'
    if style=='MELEE':
        if data.get('enemy_distance',99)==0:return False
        if weapon_reach(weapon)==1:
            if data.get('enemy_melee_reachable') is False:return False
            own,enemy=data.get('self_tile'),data.get('enemy_tile')
            if isinstance(own,dict) and isinstance(enemy,dict):
                if own.get('plane')!=enemy.get('plane') or abs(own['world_x']-enemy['world_x'])+abs(own['world_y']-enemy['world_y'])!=1:return False
    return data.get('enemy_distance',99)<=weapon_reach(weapon)


def barrage_ready(data):
    level=data.get('skills',{}).get('magic',{}).get('boosted')
    # Older packets/tests omit stats; do not invent a level for those packets.
    return type(level) is not int or level>=94


def usable_weapon(data, weapon):
    if not equipment_fits(data,weapon):return False
    if weapon_style(weapon)=='MAGIC' and not barrage_ready(data):return False
    if not can_attack_from_position(data,weapon): return False
    kind=ammo_kind(weapon)
    # Older bridge packets lack equipment metadata; preserve their existing behavior.
    if kind is None or 'two_handed' not in weapon: return True
    return any(i.get('equip_slot')==13 and kind in str(i.get('name','')).lower() and i.get('quantity',1)>0
               for i in available_items(data))


def gear_score(item,style,weapon=False):
    accuracy=float(item.get({'MELEE':'melee_attack','RANGED':'range_attack','MAGIC':'magic_attack'}[style],0))
    power=float(item.get({'MELEE':'strength_bonus','RANGED':'range_strength','MAGIC':'magic_damage'}[style],0))
    # A practical stat heuristic, not an opponent-specific DPS calculation.
    score=accuracy+power*(3 if style!='MAGIC' else 12)
    if weapon and style!='MAGIC':
        score=(score+64)/max(1,item.get('attack_speed',4) or 4)
    defence=sum(float(item.get(k,0)) for k in ('defence_stab','defence_slash','defence_crush','defence_magic','defence_range'))
    return (score,defence,float(item.get('prayer_bonus',0)),bool(item.get('equipped')))


def observe_opponent_motion(data,state,now):
    tile=data.get('enemy_tile');name=data.get('name')
    if (data.get('phase')!='COMBAT' or name in (None,'None') or not isinstance(tile,dict)
            or any(type(tile.get(k)) is not int for k in ('world_x','world_y','plane'))):
        state.pop('opponent_motion',None);return False
    point=tuple(tile[k] for k in ('world_x','world_y','plane'))
    motion=state.get('opponent_motion')
    if not motion or motion['target']!=name:
        motion=dict(target=name,tile=point,changes=[],mobile_until=0);state['opponent_motion']=motion
    if point!=motion['tile']:
        previous=motion['tile'];motion['tile']=point
        if point[2]!=previous[2] or max(abs(point[0]-previous[0]),abs(point[1]-previous[1]))>8:
            motion['changes']=[];motion['mobile_until']=0
        else:
            motion['changes']=[t for t in motion['changes'] if now-t<=3]+[now]
            if len(motion['changes'])>=3:motion['mobile_until']=now+3
    return now<motion['mobile_until']


def choose_weapon(data, allow_magic=True):
    items = available_items(data)
    weapons = [item for item in items if weapon_style(item) in ('MELEE', 'RANGED', 'MAGIC') and item.get('equip_slot', 3) == 3
               and (allow_magic or weapon_style(item)!='MAGIC') and usable_weapon(data,item)]
    reachable=[item for item in weapons if data.get('enemy_distance',99)<=weapon_reach(item)]
    if reachable:weapons=reachable
    # AGS is a finishing weapon, not the sustained-melee choice when a normal
    # melee alternative exists. Keep it available to special_candidate below.
    if any(weapon_style(i)=='MELEE' and str(i.get('name','')).lower()!='armadyl godsword' for i in weapons):
        weapons=[i for i in weapons if str(i.get('name','')).lower()!='armadyl godsword']
    prayer = data.get('enemy_prayer', 'NONE')
    if data.get('enemy_freeze_estimated_ticks',0)>=5 and data.get('self_freeze_ticks',0)<=0:
        # Exploit an existing freeze with range/melee, then use the cooldown to return under.
        # Do not chase with melee from distance or switch away from an unprotected usable style.
        cover_weapons=[item for item in weapons if weapon_style(item)=='RANGED'
                       or (weapon_style(item)=='MELEE' and data.get('enemy_distance',99)<=1)]
        if cover_weapons:
            current=next((item for item in cover_weapons if item.get('equipped') and weapon_style(item)!=prayer),None)
            preferred=('RANGED','MELEE') if prayer=='MELEE' else ('MELEE','RANGED') if prayer=='RANGED' else (
                (weapon_style(current),) if current else ('MELEE','RANGED') if data.get('enemy_distance',99)<=1 else ('RANGED','MELEE'))
            for style in preferred:
                matches=[item for item in cover_weapons if weapon_style(item)==style]
                if matches:return max(matches,key=lambda item:gear_score(item,style,True))
    if data.get('self_freeze_ticks',0)>0:
        current=next((item for item in weapons if item.get('equipped') and weapon_style(item) in ('RANGED','MAGIC')
                      and weapon_style(item)!=prayer),None)
        if current:
            return max((item for item in weapons if weapon_style(item)==weapon_style(current)),
                       key=lambda item:gear_score(item,weapon_style(current),True))
    if data.get('enemy_mobile') is True and data.get('enemy_freeze_estimated_ticks',0)<5:
        # Maintain pressure on runners without melee pathing/gear churn at every adjacent tile.
        for style in (('MAGIC','RANGED') if prayer=='RANGED' else ('RANGED','MAGIC')):
            if style==prayer:continue
            choices=[item for item in weapons if weapon_style(item)==style
                     and data.get('enemy_distance',99)<=weapon_reach(item)]
            if choices:return max(choices,key=lambda item:gear_score(item,style,True))
    if data.get('phase')=='COMBAT':
        held=next((i for i in weapons if i.get('equipped') and weapon_style(i)!=prayer
                   and data.get('enemy_distance',99)<=weapon_reach(i)),None)
        if held is not None:return held  # Maintain pressure while the current attack is still useful.
    far = data.get('enemy_distance', 99) > 1
    preferences = {
        'MELEE': ('RANGED','MAGIC','MELEE'),
        'RANGED': ('MAGIC','MELEE','RANGED') if far else ('MELEE','MAGIC','RANGED'),
        'MAGIC': ('RANGED','MELEE','MAGIC') if far else ('MELEE','RANGED','MAGIC'),
    }.get(prayer, ('RANGED','MAGIC','MELEE') if far else ('MELEE','RANGED','MAGIC'))
    for style in preferences:
        matches = [item for item in weapons if weapon_style(item) == style]
        if matches:
            return max(matches,key=lambda item:gear_score(item,style,True))
    return None


def choose_opening_weapon(data):
    weapons=[item for item in available_items(data) if weapon_style(item)=='MAGIC' and item.get('equip_slot',3)==3 and equipment_fits(data,item)]
    return max(weapons,key=lambda item:gear_score(item,'MAGIC',True)) if weapons else None


def committed_weapon(data,state,allow_magic=True):
    """Hold one usable weapon for a freeze episode, including overlapping targets."""
    if data.get('self_freeze_ticks',0)<=0:
        state.pop('frozen_weapon_lock',None)
        return choose_weapon(data,allow_magic)
    # Same-tile melee requires a step out; a frozen player cannot take that step.
    choices=dict(data)
    if data.get('enemy_distance',99)==0:
        choices={**data,**{key:[i for i in data.get(key,[]) if weapon_style(i)!='MELEE']
                            for key in ('equipment','inventory')}}
    lock=state.get('frozen_weapon_lock',{})
    if lock.get('target')==data.get('name'):
        held=next((i for i in available_items(choices) if i.get('id')==lock.get('id')
                   and usable_weapon(choices,i) and (allow_magic or weapon_style(i)!='MAGIC')),None)
        if held and str(held.get('name','')).lower()=='armadyl godsword':
            if any(weapon_style(i)=='MELEE' and str(i.get('name','')).lower()!='armadyl godsword'
                   and usable_weapon(choices,i) for i in available_items(choices)):
                held=None  # Do not preserve a finisher as the ordinary frozen attack.
        if held:
            if weapon_style(held)==data.get('enemy_prayer'):
                alternative=choose_weapon(choices,allow_magic)
                if alternative and weapon_style(alternative)!=data.get('enemy_prayer'):
                    state['frozen_weapon_lock']=dict(target=data.get('name'),id=alternative['id'])
                    return alternative
            return held
    weapon=choose_weapon(choices,allow_magic)
    if weapon:state['frozen_weapon_lock']=dict(target=data.get('name'),id=weapon['id'])
    else:state.pop('frozen_weapon_lock',None)
    return weapon


def finishing_opportunity(data):
    """LMS health-bar estimate using the kit's 99 maximum HP, not exact opponent HP."""
    ratio,scale=data.get('enemy_health_ratio'),data.get('enemy_health_scale')
    return (data.get('phase')=='COMBAT' and data.get('valid') is True
            and data.get('target_available') is not False and data.get('name') not in (None,'None')
            and isinstance(ratio,(int,float)) and isinstance(scale,(int,float))
            and 0<ratio<=scale and scale>0 and 99*ratio/scale<30)


def special_health_ready(data,instant=False):
    finish=finishing_opportunity(data)
    return data.get('my_hp',0)>=40 if finish else data.get('my_hp',0)>=60 if instant else data.get('my_hp',0)>60


def special_retry_blocked(data,state,now):
    if now>=state.get('next_spec_after',0):return False
    # A new finishing opportunity may shorten ordinary spacing, but not spam
    # failed preparation or bypass pending/cooldown/energy checks.
    return not (finishing_opportunity(data) and now-state.get('last_spec_attempt',-100)>=0.6)


def special_readiness_reason(data,state,now,monotonic,instant=False,preparing=False):
    if data.get('phase')!='COMBAT' or data.get('valid') is not True:return 'no visible combat target'
    if not special_health_ready(data,instant):return 'local HP below special threshold'
    if state.get('pending_spec') or state.get('spec_armed_by_bot'):return 'special already pending'
    if not instant and data.get('tick_scheduler_version')==1:
        from tick_scheduler import remaining_ticks
        ticks=remaining_ticks(data)
        if preparing:
            if ticks not in (3,4):return 'outside special preparation window'
        elif ticks>0:return 'waiting for observed game-tick cooldown'
        return 'special retry/spacing delay' if special_retry_blocked(data,state,monotonic) else None
    animation=data.get('attack_animation_ms',0)/1000
    remaining=max(0,data.get('attack_interval_ms',2400)/1000-(now-animation)) if animation>0 else 0
    if not instant and remaining>0.35:return 'waiting for attack cooldown'
    if not instant and data.get('food_attack_ready_ms',0)/1000-now>0.35:return 'waiting for food-added attack cooldown'
    food_remaining=(data['food_attack_ready_ms']/1000-now if 'food_attack_ready_ms' in data
                    else 1.8-(now-state.get('last_eat_time',0)))
    if food_remaining>(0 if instant else 0.35):return 'recent food; waiting for attack recovery'
    if now-state.get('last_heal_time',0)<1.2:return 'recent healing; waiting for recovery'
    if special_retry_blocked(data,state,monotonic):return 'special retry/spacing delay'
    return None


def special_ready(data,state,now,monotonic,instant=False):
    return special_readiness_reason(data,state,now,monotonic,instant) is None


def defer_food_for_attack(data,pending,now):
    return bool(pending and pending.get('target')==data.get('name') and data.get('phase')=='COMBAT'
                and data.get('my_hp',0)>45 and 0<=now-pending.get('submitted',-100)<=0.65)


def defer_food_for_spec(data,state,monotonic):
    pending=state.get('pending_spec') or {}
    started=pending.get('submitted_mono')
    return (started is not None and 0<=monotonic-started<0.6
            and data.get('phase')=='COMBAT' and data.get('name')==pending.get('target')
            and data.get('my_hp',0)>45 and data.get('self_freeze_ticks',0)==0
            and data.get('spec_energy',0)>=pending.get('energy',0))


def choose_armour(data, style, weapon=None):
    key = {'RANGED':'range_attack','MAGIC':'magic_attack','MELEE':'melee_attack'}[style]
    result = []
    for slot in (0,1,2,4,5,7,9,10,12):
        if slot==5 and weapon and weapon.get('two_handed'): continue
        candidates=[i for i in available_items(data) if i.get('equip_slot')==slot and key in i]
        if candidates:
            best=max(candidates,key=lambda i:gear_score(i,style))
            if not best['equipped']: result.append(best)
    kind=ammo_kind(weapon or {})
    if kind:
        ammo=[i for i in available_items(data) if i.get('equip_slot')==13 and kind in str(i.get('name','')).lower()]
        if ammo:
            best=max(ammo,key=lambda i:(i.get('range_strength',0),i['equipped']))
            if not best['equipped']: result.append(best)
    return result


def claws_candidate(data):
    candidate=special_candidate(data)
    return candidate if candidate and str(candidate.get('name','')).lower()=='dragon claws' else None


def special_profile(item):
    name=str(item.get('name','')).lower().strip()
    profiles={'burning claws':(35,'MELEE','MELEE',1),'dragon claws':(50,'MELEE','MELEE',1), 'armadyl godsword':(50,'MELEE','MELEE',1),
              'voidwaker':(50,'MELEE','MAGIC',1), 'zaryte crossbow':(75,'RANGED','RANGED',8),
              'dragon knife':(25,'RANGED','RANGED',4), 'dark bow':(55,'RANGED','RANGED',8)}
    if name.startswith('heavy ballista'):
        return dict(cost=65,style='RANGED',damage_style='RANGED',reach=9)
    if name.startswith('granite maul'):
        ornate=item.get('id') in (24225,24227) or 'ornate' in name
        return dict(cost=50 if ornate else 60,style='MELEE',damage_style='MELEE',reach=1,instant=True)
    if name in profiles:
        cost,style,damage,reach=profiles[name]
        return dict(cost=cost,style=style,damage_style=damage,reach=reach)
    if name.startswith('dragon dagger'):
        return {'cost':25,'style':'MELEE','damage_style':'MELEE','reach':1}
    return None


def maul_followup_ready(data):
    own,enemy=data.get('self_tile'),data.get('enemy_tile')
    if isinstance(own,dict) and isinstance(enemy,dict):
        if own.get('plane')!=enemy.get('plane') or abs(own['world_x']-enemy['world_x'])+abs(own['world_y']-enemy['world_y'])!=1:return False
    observed=max(data.get('timestamp_ms',0),data.get('control_observed_ms',0))
    age=observed-data.get('attack_animation_ms',0)
    return (data.get('enemy_distance',99)==1 and data.get('name') not in (None,'None')
            and data.get('attack_animation_target')==data.get('name')
            and data.get('interacting_name') in (None,'None',data.get('name'))
            and data.get('attack_animation_ms',0)>0 and 0<=age<=2400)


def special_block_reason(data,item,allow_protected=False):
    profile=special_profile(item)
    if profile is None:
        return 'unsupported special weapon'
    if data.get('phase')!='COMBAT' or data.get('valid') is not True:
        return 'no valid combat target'
    if data.get('my_hp',0)<40:
        return 'HP below 40; healing takes priority'
    if str(item.get('name','')).lower()=='armadyl godsword' and not finishing_opportunity(data):
        return 'godsword reserved for opponent below 30 estimated HP'
    if data.get('enemy_prayer')==profile.get('damage_style',profile['style']):
        return 'opponent protecting '+profile.get('damage_style',profile['style']).lower()
    if not equipment_fits(data,item):return 'inventory needs space to unequip weapon and shield'
    if not can_attack_from_position(data,item):
        return 'frozen and target outside weapon reach'
    if not usable_weapon(data,item):
        return 'compatible ammunition unavailable'
    if data.get('spec_energy',0)<profile['cost']:
        return f"need {profile['cost']}% special energy"
    if profile.get('instant') and not maul_followup_ready(data):
        return 'maul needs adjacent range and a recent observed attack on this opponent'
    distance=data.get('enemy_distance',99)
    if distance<=profile.get('reach',1):
        return None
    if profile.get('reach',1)==1 and distance==2 and data.get('self_freeze_ticks',1)==0:
        return None  # Allow one approach step via the normal target click.
    return 'outside special range (melee can approach one tile when free to move)'


def special_candidate(data,expected_id=None,instant_only=False):
    items=[i for i in available_items(data) if special_profile(i) and (not instant_only or special_profile(i).get('instant'))]
    items.sort(key=lambda i:(finishing_opportunity(data) and special_profile(i)['style']=='MELEE',
                            bool(special_profile(i).get('instant')),gear_score(i,special_profile(i)['style'],True)),reverse=True)
    # Never spend special energy into the matching protection prayer.
    for allow_protected in (False,):
        for item in items:
            if expected_id is not None and item.get('id')!=expected_id: continue
            profile=special_profile(item)
            if special_block_reason(data,item,allow_protected) is None:
                return dict(item,special_cost=profile['cost'],special_style=profile['style'],special_instant=profile.get('instant',False),
                            special_policy='finisher' if finishing_opportunity(data) else 'unprotected',
                            approach_steps=max(0,data.get('enemy_distance',1)-profile.get('reach',1)))
    return None


def special_status(data):
    reasons=[]
    seen=set()
    for item in available_items(data):
        if item.get('id') in seen or special_profile(item) is None:
            continue
        seen.add(item.get('id'))
        reason=special_block_reason(data,item)
        if reason:
            reasons.append(f"{item.get('name')}: {reason}")
    return '; '.join(reasons)


def special_execution_reason(data,item,target,committed=False,require_equipped=True):
    profile=special_profile(item)
    if not profile: return 'special weapon no longer equipped/recognized'
    if data.get('phase')!='COMBAT': return 'combat phase ended'
    if data.get('name')!=target or data.get('valid') is not True: return 'target changed or moved off-screen'
    if data.get('target_available') is False: return 'target fighting someone else'
    if data.get('my_hp',0)<=0: return 'local player no longer alive'
    if str(item.get('name','')).lower()=='armadyl godsword' and not finishing_opportunity(data):
        return 'godsword finishing opportunity ended'
    if data.get('my_hp',0)<40:return 'healing takes priority below 40 HP'
    if not committed and data.get('enemy_prayer')==profile.get('damage_style',profile['style']):
        return 'opponent now protecting special damage style'

    if data.get('spec_energy',0)<profile['cost']: return 'insufficient special energy'
    if require_equipped and not any(i.get('id')==item.get('id') for i in data.get('equipment',[])): return 'special weapon not observed equipped'
    if not can_attack_from_position(data,item): return 'frozen outside weapon reach'
    distance=data.get('enemy_distance',99);reach=profile.get('reach',1)
    if distance>reach and not (reach==1 and distance==2 and data.get('self_freeze_ticks',1)==0): return 'target left special range'
    return None


def special_commit_valid(data,item,target,committed=False):
    return special_execution_reason(data,item,target,committed=committed) is None


def overlap_counter_weapon(data,state,now):
    """Choose a queued step-out attack, not a currently reachable attack."""
    style=weapon_style(dict(name=data.get('weapon_name','')))
    prayer=data.get('enemy_prayer')
    frozen_under=(data.get('self_freeze_ticks',0)>0 and data.get('enemy_distance')==0)
    if frozen_under and style=='MAGIC':
        queued=dict(data,self_freeze_ticks=0)
        for kind in ('RANGED','MELEE'):
            choices=[i for i in available_items(data) if i.get('equip_slot',3)==3
                     and weapon_style(i)==kind and kind!=prayer and usable_weapon(queued,i)]
            if choices:return max(choices,key=lambda i:gear_score(i,kind,True))
    if style=='MAGIC' and not barrage_ready(data):
        queued=dict(data,self_freeze_ticks=0)
        for kind in ('RANGED','MELEE'):
            choices=[i for i in available_items(data) if i.get('equip_slot',3)==3 and weapon_style(i)==kind
                     and kind!=prayer and usable_weapon(queued,i)]
            if choices:return max(choices,key=lambda i:gear_score(i,kind,True))
        return None
    if style!=prayer or prayer not in ('MELEE','RANGED','MAGIC'):
        state.pop('overlap_prayer_candidate',None)
        return None
    key=(data.get('name'),prayer)
    if state.get('overlap_prayer_candidate')!=key:
        state['overlap_prayer_candidate']=key;state['overlap_prayer_since']=now
        return None
    if now-state.get('overlap_prayer_since',now)<0.4 or now-state.get('overlap_switch_at',-100)<1.2:return None
    # Ignore current same-tile reach solely for choosing a queued weapon; ammo
    # must still be present. Normal attack reach checks are never changed.
    queued=dict(data,self_freeze_ticks=0)
    choices=[i for i in available_items(data) if i.get('equip_slot',3)==3
             and weapon_style(i) in ('MELEE','RANGED','MAGIC')
             and weapon_style(i)!=prayer and usable_weapon(queued,i)]
    preferences=(('MELEE','MAGIC') if frozen_under else ('MAGIC','MELEE')) if prayer=='RANGED' else ('RANGED','MELEE') if prayer=='MAGIC' else ('RANGED','MAGIC')
    for kind in preferences:
        matches=[i for i in choices if weapon_style(i)==kind]
        if matches:return max(matches,key=lambda i:gear_score(i,kind,True))
    return None


def cycle_weapon(data,state,now,allow_magic=True,chooser=None):
    """Keep one normal weapon decision until this attack cycle ends."""
    chooser=committed_weapon if chooser is None else chooser
    target=data.get('name');stamp=data.get('attack_animation_ms',0)
    lock=state.get('attack_cycle_weapon')
    if lock:
        same=(data.get('phase')=='COMBAT' and data.get('valid') is True and data.get('target_available') is not False and target==lock['target']
              and stamp<=lock['baseline'] and now-lock['chosen_at']<6)
        held=next((i for i in available_items(data) if i.get('id')==lock['id']),None) if same else None
        reachable=(held is not None and data.get('enemy_distance',99)<=weapon_reach(held))
        if reachable and usable_weapon(data,held) and (allow_magic or weapon_style(held)!='MAGIC'):
            return held
        state.pop('attack_cycle_weapon',None)
    selected=chooser(data,state,allow_magic=allow_magic)
    if (selected is not None and data.get('phase')=='COMBAT' and data.get('valid') is True
            and data.get('target_available') is not False and target not in (None,'None')):
        state['attack_cycle_weapon']=dict(target=target,id=selected['id'],baseline=stamp,chosen_at=now)
    return selected
