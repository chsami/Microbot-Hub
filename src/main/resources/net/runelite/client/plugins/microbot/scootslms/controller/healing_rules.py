"""Normal healing with a conservative buffer against nearby spec weapons."""
from combat_rules import special_profile

def spec_threat(data):
    if data.get('phase') not in ('COMBAT','SEARCHING'):return False
    profile=special_profile(dict(name=data.get('enemy_weapon_name','')))
    if profile is None:return False
    reach=profile.get('reach',1)
    distance=data.get('enemy_distance',99)
    return distance<=reach+(1 if reach==1 and data.get('enemy_freeze_estimated_ticks',0)<=0 else 0)

def healing_threshold(data):
    if data.get('phase') in ('COMBAT','SEARCHING'):return 70 if spec_threat(data) else 60
    return 65

def healing_needed(data):
    # Kill refill can land after the kill/phase notification. Do not spend supplies
    # on that old HP sample while safely between fights.
    if (data.get('combat_engaged') is False and data.get('phase')!='COMBAT'
            and (data.get('post_kill_loot_window') is True or data.get('awaiting_kill_key') is True)
            and not data.get('fog_danger') and not data.get('fog_damage_recent')):
        return False
    hp=data.get('my_hp')
    return type(hp) is int and 0<hp<=healing_threshold(data)

def healing_urgent(data):
    return healing_needed(data) and (data['my_hp']<40 or spec_threat(data))


def healing_interrupt_ready(data,state,now):
    return (data.get('phase')=='COMBAT' and healing_urgent(data)
            and not state.get('handling_healing') and not state.get('handling_protection')
            and not data.get('menu_open') and now-state.get('last_eat_time',0)>=1.8)


def routine_food_deferred(data,state,now):
    """Bounded launch opportunity after a confirmed meal; emergency healing wins."""
    if (not healing_needed(data) or healing_urgent(data) or data.get('my_hp',0)<=45
            or data.get('phase')!='COMBAT' or data.get('valid') is not True
            or data.get('target_available') is False or data.get('enemy_line_of_sight') is False):return False
    from combat_rules import usable_weapon
    if not any(usable_weapon(data,i) for i in data.get('equipment',[]) if i.get('equip_slot')==3):return False
    window=state.get('routine_food_attack_window')
    return bool(window and data.get('name')==window['target']
                and 0<=now-window['confirmed']<=4.8
                and data.get('attack_animation_ms',0)<=window['baseline'])
