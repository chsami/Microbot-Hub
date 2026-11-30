"""Bounded descriptive swap and tick summaries. Correlation is not causation."""
import collections,json,math
class TimingReview:
 def __init__(self):self.swaps=collections.deque(maxlen=300);self.launches=collections.deque(maxlen=300);self.observed=collections.deque(maxlen=300);self.counters=collections.Counter()
 def consume(self,line):
  try:
   if line.startswith('[SWAP TIMING] '):
    e=json.loads(line.split('] ',1)[1]);self.counters['swap_'+e['event']]+=1
    if e['event'] in ('observed','unconfirmed','context_changed'):self.swaps.append(e)
   elif line.startswith('[TICK ENGINE] '):
    e=json.loads(line.split('] ',1)[1])
    if e.get('stage')=='LAUNCH':self.launches.append(e)
    elif e.get('stage')=='OBSERVED':
     if not self.observed or (e.get('target'),e.get('attack_tick'))!=(self.observed[-1].get('target'),self.observed[-1].get('attack_tick')):self.observed.append(e)
  except (ValueError,KeyError,TypeError):pass
 def summary(self):
  groups={}
  for kind in ('weapon','armour_or_ammo'):
   done=[e for e in self.swaps if e.get('kind')==kind and e.get('event')=='observed'];ms=sorted(e['elapsed_ms'] for e in done)
   groups[kind]=dict(observed=len(done),mean_ms=round(sum(ms)/len(ms)) if ms else None,p95_ms=ms[max(0,math.ceil(.95*len(ms))-1)] if ms else None,tick_deltas=dict(collections.Counter(str(e.get('elapsed_ticks')) for e in done)))
  launches=list(self.launches);late=[e for e in launches if e.get('late_ticks',0)>0]
  linked=[]
  for e in late:
   swaps=[s for s in self.swaps if s.get('target')==e.get('target') and s.get('attack_tick')==e.get('attack_tick') and s.get('event')=='observed' and s.get('observed_tick',999999)<=e.get('tick',-1)]
   if swaps:linked.append(dict(plan=e.get('plan'),target=e.get('target'),tick=e.get('tick'),late_ticks=e.get('late_ticks'),swaps=[dict(item=s.get('item'),kind=s.get('kind'),reason=s.get('reason'),elapsed_ms=s.get('elapsed_ms'),elapsed_ticks=s.get('elapsed_ticks'),ticks_remaining_at_observation=s.get('ticks_remaining_at_observation')) for s in swaps]))
  intervals=[]
  for before,after in zip(self.observed,list(self.observed)[1:]):
   if before.get('target')!=after.get('target'):continue
   ticks=after.get('attack_tick',0)-before.get('attack_tick',0);speed=before.get('attack_interval_ms')
   if ticks>0 and type(speed) in (int,float):
    expected=math.ceil(speed/600)
    intervals.append(dict(target=after.get('target'),from_tick=before.get('attack_tick'),to_tick=after.get('attack_tick'),weapon=before.get('weapon'),actual_ticks=ticks,weapon_cooldown_ticks=expected,extra_ticks=max(0,ticks-expected)))
  return dict(observed_attack_intervals=intervals[-30:],counters=dict(self.counters),swaps=groups,normal_launches=len(launches),late_launches=len(late),late_ticks=dict(collections.Counter(str(e.get('late_ticks',0)) for e in launches)),late_launches_with_same_cycle_swaps=linked[-20:],note='Rolling sampled log evidence, not per-match totals. Swap proximity alone does not establish a delay; compare healing, protection, range, freeze and cooldown. Observed latency is an upper bound from bridge polling, not server acknowledgement.')
