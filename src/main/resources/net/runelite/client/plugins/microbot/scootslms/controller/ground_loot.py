"""Nearby gear upgrades only; pickup is confirmed before any old item disposal."""
from combat_rules import available_items,weapon_style,gear_score,usable_weapon,ammo_kind
from gear_cleanup import STATS,dedicated_spec_rank
from loot_rules import key_count

def context(data):
 return (data.get('ground_loot_version')==1 and data.get('lms_match_active') is True
         and data.get('in_instance') is True and data.get('combat_engaged') is False
         and data.get('phase') in ('COMBAT','SEARCHING','LOOTING','NAVIGATING')
         and data.get('self_freeze_ticks',1)==0 and data.get('my_hp',0)>45
         and not data.get('fog_damage_recent') and not data.get('awaiting_kill_key')
         and not data.get('loot_priority_active') and key_count(data)==0
         and not data.get('menu_open') and not data.get('spec_enabled'))

def free_slots(data):
 return 28-len({i['slot'] for i in data.get('inventory',[]) if type(i.get('slot')) is int and 1<=i['slot']<=28 and i.get('quantity',1)>0})

def identity(item):return tuple(item.get(k) for k in ('id','world_x','world_y','plane'))

def upgrade_reason(data,item):
 owned=available_items(data)
 if any(i.get('id')==item.get('id') for i in owned):return None
 slot=item.get('equip_slot')
 if slot not in (0,1,2,3,4,5,7,9,10,12) or any(type(item.get(k)) not in (int,float) for k in STATS):return None
 peers=[i for i in owned if i.get('equip_slot')==slot]
 if any(any(type(i.get(k)) not in (int,float) for k in STATS) for i in peers):return None
 rank=dedicated_spec_rank(item)
 if rank:
  best=max((dedicated_spec_rank(i) for i in owned),default=0)
  return 'preferred special weapon' if rank>best else None
 if slot==3:
  style=weapon_style(item)
  if style not in ('MELEE','RANGED','MAGIC') or not usable_weapon(data,item):return None
  # Require ammunition we already have, including for a previously absent style.
  kind=ammo_kind(item)
  if kind and not any(kind in str(i.get('name','')).lower() and i.get('quantity',1)>0 for i in owned):return None
  peers=[i for i in peers if weapon_style(i)==style and dedicated_spec_rank(i)==0]
  score=gear_score(item,style,True)[:2]
  if score[0]<=0:return None
  if not peers or score>max(gear_score(i,style,True)[:2] for i in peers):return style.lower()+' weapon upgrade'
  return None
 for style,keys in [('MELEE',('melee_attack','strength_bonus')),('RANGED',('range_attack','range_strength')),('MAGIC',('magic_attack','magic_damage'))]:
  if not any(item.get(k,0)>0 for k in keys):continue
  score=gear_score(item,style)[:2]
  if not peers or score>max(gear_score(i,style)[:2] for i in peers):return style.lower()+' equipment upgrade'
 return None

def choose(data,excluded=(),require_space=True):
 if not context(data) or (require_space and free_slots(data)<1):return None
 choices=[]
 for item in data.get('ground_loot',[]):
  if identity(item) in excluded or not item.get('available') or not 0<=item.get('path_steps',99)<=4:continue
  reason=upgrade_reason(data,item)
  if reason:choices.append(dict(item=item,reason=reason))
 return min(choices,key=lambda p:(p['item']['path_steps'],-dedicated_spec_rank(p['item']))) if choices else None


def upgrade_labels(data):
 """Display only corroborated nearby upgrades, independent of pickup timing."""
 labels=[]
 if data.get('lms_match_active') is not True:return labels
 for item in data.get('ground_loot',[]):
  if not item.get('available') or not 0<=item.get('path_steps',99)<=4:continue
  if any(type(item.get(k)) is not int for k in ('world_x','world_y','plane')):continue
  reason=upgrade_reason(data,item)
  if reason:
   labels.append(dict(id=item['id'],name=str(item.get('name',''))[:70],world_x=item['world_x'],world_y=item['world_y'],plane=item['plane'],distance=item['path_steps'],reason=reason))
  if len(labels)>=16:break
 return labels
