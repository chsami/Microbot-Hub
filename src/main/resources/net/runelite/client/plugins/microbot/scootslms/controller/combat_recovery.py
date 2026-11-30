"""Post-cast defence and bounded combat variety; no input or invented cooldowns."""
from random import random,choice
from combat_rules import available_items,weapon_style,usable_weapon,gear_score,special_profile,weapon_reach
from equipment_space import equipment_fits
from tick_scheduler import remaining_ticks
MAGIC_ANIMATIONS={1978,1979,1167,7855}
DEFENCE=('defence_stab','defence_slash','defence_crush','defence_magic','defence_range')

def cycle(data):return (data.get('name'),data.get('attack_animation_tick',-1),data.get('attack_animation_ms',0))

def incoming(data):
 style=data.get('enemy_attack_style') if 0<=data.get('enemy_attack_age_ticks',999)<=2 else data.get('enemy_style')
 return style if style in ('MELEE','RANGED','MAGIC') else 'UNKNOWN'

def defence_score(item,style):
 if any(type(item.get(k)) not in (int,float) for k in DEFENCE):return None
 general=sum(item[k] for k in DEFENCE)
 main=item['defence_magic'] if style=='MAGIC' else item['defence_range'] if style=='RANGED' else sum(item[k] for k in DEFENCE[:3])/3 if style=='MELEE' else general/5
 return (main,general)

def tank_items(data):
 style=incoming(data);items=available_items(data);result=[]
 for slot in (4,7):
  current=next((i for i in items if i.get('equipped') and i.get('equip_slot')==slot),None)
  if not current or current.get('magic_attack',0)<=0:continue
  old=defence_score(current,style)
  candidates=[i for i in items if i.get('equip_slot')==slot and defence_score(i,style) is not None and equipment_fits(data,i)]
  if old is not None and candidates:
   best=max(candidates,key=lambda i:(defence_score(i,style),i.get('equipped',False)))
   if best['id']!=current['id'] and defence_score(best,style)>old:result.append(best)
 return result

def damage_armour(data,style,slots):
 result=[]
 for slot in slots:
  items=[i for i in available_items(data) if i.get('equip_slot')==slot and type(i.get({'MAGIC':'magic_attack','RANGED':'range_attack','MELEE':'melee_attack'}[style])) in (int,float) and equipment_fits(data,i)]
  if items:
   best=max(items,key=lambda i:gear_score(i,style))
   if not best.get('equipped'):result.append(best)
 return result

def varied_choice(base,data,roll=random,pick=choice,allow_magic=True):
 if base is None:return None
 if weapon_style(base) not in ('MELEE','RANGED','MAGIC'):return base
 if roll()>=0.20:return base
 alternatives=[]
 for style in ('MELEE','RANGED','MAGIC'):
  if style==weapon_style(base) or style==data.get('enemy_prayer') or (style=='MAGIC' and not allow_magic):continue
  if style=='MAGIC' and data.get('enemy_freeze_estimated_ticks',0)>=5 and weapon_style(base)!='MAGIC':continue
  items=[i for i in available_items(data) if weapon_style(i)==style and not special_profile(i) and usable_weapon(data,i) and data.get('enemy_distance',99)<=weapon_reach(i)]
  if items:alternatives.append(max(items,key=lambda i:gear_score(i,style,True)))
 return pick(alternatives) if alternatives else base

def feint_weapon(data,planned,roll=random,pick=choice):
 remaining=remaining_ticks(data)
 if (remaining is None or remaining<4 or data.get('my_hp',0)<70 or data.get('widget_selected') or data.get('spec_enabled') or roll()>=0.15):return None
 items=[i for i in available_items(data) if not i.get('equipped') and i['id']!=planned['id'] and weapon_style(i) in ('MELEE','RANGED')
        and weapon_style(i)!=weapon_style(planned) and not special_profile(i) and usable_weapon(data,i)
        and data.get('enemy_distance',99)<=weapon_reach(i)]
 return pick(items) if items else None


def failed_cast_fallback(detail,data,state,now):
 """Two consecutive unconfirmed casts yield briefly to a reachable normal attack."""
 if weapon_style(dict(name=detail.get('start',{}).get('weapon_name','')))!='MAGIC':
  state.pop('failed_cast_sequence',None);return False
 target=detail.get('target')
 if target!=data.get('name') or data.get('phase')!='COMBAT':return False
 previous=state.get('failed_cast_sequence',{})
 count=previous.get('count',0)+1 if previous.get('target')==target else 1
 state['failed_cast_sequence']=dict(target=target,count=count)
 if count<2:return False
 alternatives=[i for i in available_items(data) if weapon_style(i) in ('MELEE','RANGED')
   and not special_profile(i) and usable_weapon(data,i) and data.get('enemy_distance',99)<=weapon_reach(i)]
 if not alternatives:return False
 state['magic_retry_after']=now+6
 state.pop('attack_retry',None)
 state.pop('failed_cast_sequence',None)
 return True
