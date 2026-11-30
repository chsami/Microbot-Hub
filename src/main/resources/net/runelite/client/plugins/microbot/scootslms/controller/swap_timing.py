"""Non-blocking equipment observation; no inputs or sleeps."""
import json,time
from tick_scheduler import remaining_ticks
class SwapTiming:
 def __init__(self,emit=None):
  self.emit=emit or (lambda e:print('[SWAP TIMING] '+json.dumps(e)))
  self.pending={};self.sequence=0;self.record_errors=0
 def notify(self,event):
  try:self.emit(event)
  except Exception:
   self.record_errors+=1  # Diagnostic consumers cannot own the control flow.
 def submitted(self,data,item,reason='loadout',now=None):
  now=time.monotonic() if now is None else now
  self.observe(data,now)
  key=item['id']
  if key in self.pending:
   self.notify(dict(self.pending[key]['event'],event='retry',tick=data.get('game_tick')));return
  self.sequence+=1
  event=dict(event='submitted',sequence=self.sequence,item_id=key,item=item.get('name'),slot=item.get('equip_slot'),kind='weapon' if item.get('equip_slot')==3 else 'armour_or_ammo',reason=reason,target=data.get('name'),tick=data.get('game_tick'),attack_tick=data.get('attack_animation_tick'),ticks_remaining=remaining_ticks(data),timestamp_ms=int(time.time()*1000),process_id=data.get('process_id'))
  self.pending[key]=dict(event=event,started=now);self.notify(event)
 def observe(self,data,now=None):
  now=time.monotonic() if now is None else now
  equipped={i.get('id') for i in data.get('equipment',[])}
  for key,pending in list(self.pending.items()):
   e=pending['event'];elapsed=now-pending['started']
   changed=(data.get('process_id')!=e['process_id'] or data.get('game_tick',0)<(e['tick'] or 0) or data.get('phase') not in ('COMBAT','COUNTDOWN','LOOTING','NAVIGATING'))
   outcome='context_changed' if changed else 'observed' if key in equipped else 'unconfirmed' if elapsed>=1.5 else None
   if outcome:
    self.notify(dict(e,event=outcome,observed_tick=data.get('game_tick'),elapsed_ms=round(elapsed*1000),elapsed_ticks=(data['game_tick']-e['tick'] if type(data.get('game_tick')) is int and type(e['tick']) is int else None),ticks_remaining_at_observation=remaining_ticks(data)))
    self.pending.pop(key,None)
