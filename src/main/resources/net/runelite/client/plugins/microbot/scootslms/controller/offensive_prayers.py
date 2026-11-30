"""Basic offensive prayer selection for the current attack style."""
CHAINS={
    'RANGED': [[('EAGLE_EYE',44),('HAWK_EYE',26),('SHARP_EYE',8)]],
    'MAGIC': [[('MYSTIC_MIGHT',45),('MYSTIC_LORE',27),('MYSTIC_WILL',9)]],
    'MELEE': [[('INCREDIBLE_REFLEXES',34),('IMPROVED_REFLEXES',16),('CLARITY_OF_THOUGHT',7)],
              [('ULTIMATE_STRENGTH',31),('SUPERHUMAN_STRENGTH',13),('BURST_OF_STRENGTH',4)]],
}


def desired_boosts(data,style):
    skills=data.get('skills',{})
    in_lms=data.get('lms_match_active') is True and data.get('in_instance') is True
    prayer=skills.get('prayer',{})
    level=prayer.get('boosted',0) if in_lms else prayer.get('base',0)
    # In LMS the effective kit stats can differ from the account's base levels.
    defence=skills.get('defence',{}).get('boosted',0)
    advanced={'MELEE':('PIETY',70),'RANGED':('RIGOUR',74),'MAGIC':('AUGURY',77)}.get(style)
    if in_lms and defence>=70 and advanced and level>=advanced[1]:
        return [advanced[0]]
    return [next((name for name,required in chain if level>=required),None)
            for chain in CHAINS.get(style,[]) if any(level>=required for _,required in chain)]


def missing_boosts(data,style):
    prayers=data.get('offensive_prayers',{})
    return [name for name in desired_boosts(data,style) if prayers.get(name,{}).get('active') is not True]


def boost_window(data,now,minimum=1.4):
    if data.get('phase')!='COMBAT': return data.get('phase')=='COUNTDOWN'
    if data.get('widget_selected') or data.get('ice_barrage_selected') or data.get('spec_enabled'): return False
    if data.get('tick_scheduler_version')==1:
        from tick_scheduler import preparation_window
        return preparation_window(data,minimum)
    stamp=data.get('attack_animation_ms',0)/1000
    if stamp<=0 or data.get('attack_animation_target')!=data.get('name'): return False
    elapsed=now-stamp
    interval=max(1.2,min(4.8,data.get('attack_interval_ms',2400)/1000))
    return 0<=elapsed<5 and interval-elapsed>=minimum
