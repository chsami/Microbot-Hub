"""Protection from observed enemy equipment, without an unknown-means-melee fallback."""

def melee_spec_observed(data):
    return (data.get('enemy_attack_style')=='MELEE' and data.get('enemy_attack_animation') in (1062,11277,7514,7644)
            and 0<=data.get('enemy_attack_age_ticks',999)<=2)


def desired_protection(data):
    current=data.get('my_prayer','NONE')
    style=data.get('protection_choice',data.get('enemy_style','NONE'))
    distance=data.get('enemy_distance',99)
    observed_weapon=(type(data.get('enemy_weapon_id')) is int and data['enemy_weapon_id']>0
                     and data.get('phase')=='COMBAT')
    if data.get('valid') is not True and not observed_weapon: return current
    weapon=str(data.get('enemy_weapon_name','')).lower()
    # Close dagger/claw threats must not inherit an old ranged/magic hold.
    if distance<=1 and (weapon.startswith('dragon dagger') or 'claws' in weapon):return 'MELEE'
    if melee_spec_observed(data):return 'MELEE'
    # A real staff melee swing outranks a rapid-equipment-change hold.
    if (distance<=1 and data.get('enemy_attack_style')=='MELEE'
            and data.get('enemy_attack_animation') in (412,413,414,417,418,419,386,390,392,437,438,439,440)
            and 0<=data.get('enemy_attack_age_ticks',999)<=6
            and ('staff' in weapon or 'wand' in weapon)):
        return 'MELEE'
    if style in ('RANGED','MAGIC'): return style
    # Two tiles conservatively covers a melee approach or halberd reach.
    if style=='MELEE' and distance<=2: return 'MELEE'
    # Distance/unknown equipment alone is not a replacement prayer. Retain
    # protection until an observed ranged/magic weapon supplies the next choice.
    return current


def melee_protection_urgent(data,state,now):
    return (data.get('protection_version')==4 and data.get('phase')=='COMBAT'
            and not state.get('handling_protection') and not data.get('menu_open')
            and desired_protection(data)=='MELEE' and data.get('my_prayer')!='MELEE'
            and now>=state.get('protection_widget_retry_after',0)
            and now>=state.get('attack_launch_until',0)
            and now-state.get('last_protection_attempt',-100)>=0.6)


def prayer_reaction_ready(data,state,now,draw=None):
    """One bounded decision per stable switch; never sleep the combat loop."""
    if not state.get('prayer_reaction_variation'):return True
    desired=desired_protection(data)
    key=(data.get('name'),desired,data.get('enemy_weapon_id'))
    observed=(data.get('enemy_attack_style')==desired and 0<=data.get('enemy_attack_age_ticks',999)<=1)
    if (data.get('phase')!='COMBAT' or data.get('my_prayer') in (None,'NONE',desired)
            or data.get('my_hp',99)<=45 or melee_spec_observed(data)
            or (desired=='MELEE' and data.get('enemy_distance',99)<=2) or observed):
        state.pop('prayer_reaction',None);return True
    pending=state.get('prayer_reaction')
    if not pending or pending['key']!=key:
        if draw is None:
            import random
            draw=random.random
        sample=draw()
        delay=0.55 if sample<0.10 else 0.18 if sample<0.35 else 0.0
        pending=dict(key=key,ready_at=now+delay)
        state['prayer_reaction']=pending
    return now>=pending['ready_at']


def protection_switch_ready(data,state,now):
    if data.get('phase')!='COMBAT': return True
    desired=desired_protection(data)
    if not prayer_reaction_ready(data,state,now):return False
    urgent_melee=desired=='MELEE' and (data.get('enemy_distance',99)<=2 or melee_spec_observed(data))
    if now<state.get('attack_launch_until',0) and not urgent_melee: return False
    if now-state.get('last_protection_attempt',-100)<(0.15 if urgent_melee else 0.6): return False
    if desired=='MELEE': return True
    key=(data.get('name'),desired)
    if state.get('protection_candidate')!=key:
        state['protection_candidate']=key
        state['protection_candidate_since']=now
        return False
    return now-state.get('protection_candidate_since',now)>=0.2


def protection_urgent(data,state,now):
    desired=desired_protection(data)
    if (data.get('protection_version')!=4 or data.get('phase')!='COMBAT'
            or state.get('handling_protection') or state.get('handling_healing') or data.get('menu_open')
            or desired not in ('MELEE','RANGED','MAGIC') or desired==data.get('my_prayer')
            or now<state.get('protection_widget_retry_after',0)):
        return False
    return protection_switch_ready(data,state,now)


def reserve_attack_preparation(state,now):
    # Bounded once per launch opportunity: no rolling extension that could
    # indefinitely suppress protection when preparation repeatedly fails.
    if now-state.get('last_attack_preparation_at',-100)>=1.2:
        state['last_attack_preparation_at']=now
        state['attack_launch_until']=max(state.get('attack_launch_until',0),now+0.75)


def observe_protection_switches(data,state,now):
    """Hold through rapid equipment changes; react to real attacks."""
    data.pop('protection_choice',None);data.pop('protection_hold_active',None)
    target=data.get('name')
    if data.get('phase')!='COMBAT' or target in (None,'None'):
        state.pop('protection_observer',None);return
    style=data.get('enemy_equipment_style',data.get('enemy_style','NONE'))
    observer=state.get('protection_observer')
    if not observer or observer['target']!=target:
        observer=dict(target=target,style=style,changed=now,changes=[],hold=False,choice=data.get('my_prayer','NONE'),attack=None)
        state['protection_observer']=observer
    if style!=observer['style']:
        if style in ('RANGED','MAGIC','MELEE') and observer['style'] in ('RANGED','MAGIC','MELEE'):
            observer['changes']=[t for t in observer['changes'] if now-t<=2.4]+[now]
            if len(observer['changes'])>=2 and not observer['hold']:
                observer['hold']=True;observer['choice']=data.get('my_prayer','NONE')
                if observer['choice'] not in ('RANGED','MAGIC','MELEE'):observer['choice']=style
        else:
            observer['changes']=[];observer['hold']=False
        observer['style']=style;observer['changed']=now
    if observer['hold'] and now-observer['changed']>=2.0:
        observer['hold']=False;observer['changes']=[]
    if not observer['hold']:return
    attack=data.get('enemy_attack_style','NONE')
    marker=(data.get('enemy_attack_tick',-1),attack)
    age=data.get('enemy_attack_age_ticks',999)
    if attack in ('RANGED','MAGIC','MELEE') and 0<=age<=2 and marker!=observer['attack']:
        observer['choice']=attack;observer['attack']=marker
    # Hold the current prayer when no attack evidence is available. No guessed
    # animation from a held weapon, and no repeated switching on the same event.
    data['protection_choice']=observer['choice']
    data['protection_hold_active']=True


def direct_prayer_context_unchanged(before,after):
    """Only a tabless direct action can preserve an in-progress input sequence."""
    fields=('phase','name','process_id','canvas_width','canvas_height','active_tab',
            'widget_selected','ice_barrage_selected','selected_spell','menu_open')
    return (after.get('valid') is not False and all(before.get(k)==after.get(k) for k in fields)
            and [(i.get('equip_slot'),i.get('id')) for i in before.get('equipment',[])]
                ==[(i.get('equip_slot'),i.get('id')) for i in after.get('equipment',[])])
