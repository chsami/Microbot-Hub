from fog_rules import damaging_fog
"""LMS key and nearby chest selection. Chests give equipment, not points."""
KEY_NAMES={'bloody key','bloodier key'}


def key_count(data):
    return sum(item.get('quantity',0) for item in data.get('inventory',[])
               if isinstance(item,dict) and str(item.get('name','')).lower() in KEY_NAMES)


def choose_chest(data):
    if damaging_fog(data) or data.get('loot_version')!=2 or data.get('phase')!='LOOTING' or data.get('combat_engaged') or key_count(data)<=0:
        return None
    candidates=[chest for chest in data.get('loot_chests',[]) if chest.get('id')==29069
                and 0<=chest.get('distance',99)<=12 and isinstance(chest.get('point'),dict)]
    return min(candidates,key=lambda chest:chest['distance']) if candidates else None


def loot_context_valid(data, chest, menu=False):
    if damaging_fog(data) or data.get('phase')!='LOOTING' or data.get('combat_engaged') or key_count(data)<=0:
        return False
    keys=('id','scene_x','scene_y')
    if not any(all(current.get(key)==chest.get(key) for key in keys) for current in data.get('loot_chests',[])):
        return False
    if menu:
        entry=data.get('chest_menu')
        if not isinstance(entry,dict) or not all(entry.get(key)==chest.get(key) for key in keys):
            return False
    return True
