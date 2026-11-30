"""Conservative post-chest disposal of clearly dominated, known equipment."""
from combat_rules import available_items,weapon_style,special_profile,ammo_kind,usable_weapon
STATS=('melee_attack','range_attack','magic_attack','strength_bonus','range_strength','magic_damage',
       'defence_stab','defence_slash','defence_crush','defence_magic','defence_range','prayer_bonus')
# Restrict old gear to ordinary equipment; unknown passives/set pieces are retained.
OLD_PREFIXES=('rune crossbow','dragon crossbow','abyssal whip','ancient staff','ghostly ','mystic ',
              "black d'hide","blue d'hide","red d'hide","green d'hide",'rune platelegs',
              'rune platebody','rune kiteshield','rune full helm','rune boots','climbing boots',
              'combat bracelet','amulet of strength','amulet of glory',"torag's platelegs")


def clear_upgrade(old,new):
    slot=old.get('equip_slot')
    if slot not in (0,2,3,4,5,7,9,10) or new.get('equip_slot')!=slot or old.get('id')==new.get('id'):return False
    if not str(old.get('name','')).lower().startswith(OLD_PREFIXES):return False
    if special_profile(old) or weapon_style(old)=='SPEC':return False
    if any(type(item.get(key)) not in (int,float) for item in (old,new) for key in STATS):return False
    if slot==3:
        style=weapon_style(old)
        if style not in ('MELEE','RANGED','MAGIC') or weapon_style(new)!=style:return False
        if ammo_kind(old)!=ammo_kind(new) or old.get('two_handed')!=new.get('two_handed'):return False
        if not old.get('attack_speed') or not new.get('attack_speed') or new['attack_speed']>old['attack_speed']:return False
    return all(new[k]>=old[k] for k in STATS) and any(new[k]>old[k] for k in STATS)


def dedicated_spec_rank(item):
    name=str(item.get('name','')).lower().strip()
    if name=='voidwaker':return 6
    if name=='dragon claws':return 5
    if name=='burning claws':return 4
    if name=='armadyl godsword':return 3
    if name.startswith('granite maul'):return 2
    if name.startswith('dragon dagger'):return 1
    return 0


def single_spec_keeper(data):
    # A preference for this controller, not a claim of universal PvP damage ranking.
    choices=[item for item in available_items(data) if dedicated_spec_rank(item)>0]
    return max(choices,key=lambda item:(dedicated_spec_rank(item),bool(item.get('equipped')),-item.get('id',0))) if choices else None


def cleanup_pairs(before,data):
    current=available_items(data);previous_ids={i.get('id') for i in before}
    new_items=[i for i in current if i.get('id') not in previous_ids]
    result=[]
    for old in current:
        if old.get('id') not in previous_ids or old.get('quantity',1)!=1:continue
        if sum(i.get('id')==old.get('id') for i in current)!=1:continue
        replacement=next((i for i in new_items+current if clear_upgrade(old,i)),None)
        if replacement:result.append(dict(old_id=old['id'],new_id=replacement['id']))
    keeper=single_spec_keeper(data)
    if keeper:
        for old in current:
            if (old.get('id')!=keeper.get('id') and dedicated_spec_rank(old)>0
                    and old.get('quantity',1)==1 and sum(i.get('id')==old.get('id') for i in current)==1):
                result.append(dict(old_id=old['id'],new_id=keeper['id'],kind='redundant_spec'))
    return result


def cleanup_context(data,pair,require_equipped=False,menu=False):
    if (data.get('cleanup_version')!=1 or data.get('lms_match_active') is not True
            or data.get('in_instance') is not True or (data.get('post_kill_loot_window') is not True and data.get('ground_loot_cleanup') is not True)
            or data.get('combat_engaged') is not False or data.get('phase') not in ('COMBAT','LOOTING','NAVIGATING','SEARCHING')):return False
    items=available_items(data)
    old=next((i for i in items if i.get('id')==pair['old_id']),None)
    new=next((i for i in items if i.get('id')==pair['new_id']),None)
    if not old or not new or old.get('quantity',1)!=1:return False
    if pair.get('kind')=='redundant_spec':
        keeper=single_spec_keeper(data)
        if (not keeper or keeper.get('id')!=new.get('id') or dedicated_spec_rank(old)<=0
                or old.get('id')==new.get('id') or dedicated_spec_rank(new)<dedicated_spec_rank(old)):return False
    elif not clear_upgrade(old,new):return False
    if sum(i.get('id')==pair['old_id'] for i in items)!=1:return False
    if require_equipped and (not new.get('equipped') or old.get('equipped')):return False
    if menu:
        entry=data.get('drop_menu')
        if not isinstance(entry,dict) or str(entry.get('action','')).lower() not in ('drop','discard') or entry.get('item_id')!=old['id'] or entry.get('slot')!=old.get('slot'):return False
    return True


def inventory_room_pair(data):
    """Free one carried slot using an already-owned keeper, never a ground wish."""
    items=available_items(data);keeper=single_spec_keeper(data)
    for old in items:
        if old.get('equipped') or old.get('quantity',1)!=1:continue
        if sum(i.get('id')==old.get('id') for i in items)!=1:continue
        if str(old.get('name','')).strip().lower()=='vial':
            return dict(old_id=old['id'],kind='empty_vial')
    for old in items:
        if old.get('equipped') or old.get('quantity',1)!=1:continue
        if sum(i.get('id')==old.get('id') for i in items)!=1:continue
        if keeper and old['id']!=keeper['id'] and dedicated_spec_rank(old)>0:
            return dict(old_id=old['id'],new_id=keeper['id'],kind='redundant_spec')
        replacement=next((new for new in items if clear_upgrade(old,new) and (new.get('equip_slot')!=3 or usable_weapon(data,new))),None)
        if replacement:return dict(old_id=old['id'],new_id=replacement['id'],kind='owned_upgrade')
    return None
