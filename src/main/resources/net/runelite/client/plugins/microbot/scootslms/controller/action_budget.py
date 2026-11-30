"""Measured optional-work admission; never suppress essential attacks/defence."""
from collections import defaultdict,deque
import math,time
from tick_scheduler import remaining_ticks
class ActionBudget:
 def __init__(self):self.samples=defaultdict(lambda:deque(maxlen=48))
 def observe_swap(self,event):
  if event.get('event')!='observed':return
  value=event.get('elapsed_ms')
  if type(value) in (int,float) and math.isfinite(value) and 0<=value<=5000:
   self.samples[event.get('kind','armour_or_ammo')].append(value)
 def estimate_ms(self,kind):
  values=sorted(self.samples[kind])
  return max(250,values[max(0,math.ceil(len(values)*.9)-1)]) if values else 700
 def optional_fits(self,data,kind='armour_or_ammo',now_ms=None,reserve_ms=350):
  remaining=remaining_ticks(data)
  if remaining is None or remaining<=1:return False
  now_ms=time.time()*1000 if now_ms is None else now_ms
  tick_ms=data.get('game_tick_ms')
  age=max(0,now_ms-tick_ms) if type(tick_ms) in (int,float) else 0
  # Launch is queued one tick before ready; preserve its full input budget.
  slack=(remaining-1)*600-age
  return slack>=self.estimate_ms(kind)+reserve_ms
