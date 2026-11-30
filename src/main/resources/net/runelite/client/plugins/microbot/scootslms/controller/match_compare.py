"""Descriptive match comparisons and evidence-led review priorities; no auto input."""
from statistics import median

def features(report):
 a=report.get('attacks',{});n=a.get('submitted',0);t=report.get('timing_summary',{});launches=t.get('normal_launches',0)
 return dict(confirmation_rate=round(a.get('observed',0)/n,3) if n else None,unconfirmed_rate=round(a.get('unconfirmed',0)/n,3) if n else None,late_launch_rate=round(t.get('late_launches',0)/launches,3) if launches else None,
             food_consumed=report.get('actions',{}).get('Food consumed'),brew_doses=report.get('actions',{}).get('Brew doses'),own_zero_hitsplats=report.get('damage',{}).get('outgoing_zero_hitsplats_total') if report.get('damage') else None)

def comparison(current,previous):
 now=features(current);before=features(previous) if previous else {};tail=current.get('terminal_window',[]);last=tail[-1] if tail else {};terminal=tail[-10:];priorities=[]
 if any(x.get('fog_danger') or x.get('fog_damage_recent') for x in terminal):priorities.append(dict(evidence='Gas danger recorded in final ten sampled ticks',review='Check escape, freeze and loot interruption in that interval; this alone does not prove gas dealt the killing hit'))
 if last.get('food_remaining')==0 and last.get('brew_doses_remaining')==0:priorities.append(dict(evidence='Final recorded state had no food or brew doses',review='Review earlier healing efficiency and damage exposure; exhaustion does not establish cause of death'))
 diagnostics=current.get('diagnostic_reasons',{})
 if sum(v for k,v in diagnostics.items() if 'unconfirmed' in k or 'timeout' in k or 'deadline' in k)>=2:priorities.append(dict(evidence='Multiple attacks lacked confirmation',review='Inspect matching target/range/LOS and animation evidence before altering gear or timing'))
 late=current.get('timing_summary',{}).get('late_launches_with_same_cycle_swaps',[])
 if len(late)>=2:priorities.append(dict(evidence=f'{len(late)} late launches had observed swaps in the same cycle',review='Check remaining ticks at swap observation and healing/protection interruptions; fix avoidable launch-path work only when source confirms it'))
 return dict(current=now,previous=before,deltas={k:round(v-before[k],3) for k,v in now.items() if type(v) in (int,float) and type(before.get(k)) in (int,float)},
  comparability=dict(current_kit=current.get('kit'),previous_kit=previous.get('kit') if previous else None,same_known_build=bool(previous and current.get('loaded_build_id') and current.get('loaded_build_id')==previous.get('loaded_build_id')),same_known_kit=bool(previous and current.get('kit') and current.get('kit')==previous.get('kit'))),
  terminal_evidence=dict(outcome=current.get('outcome_evidence',dict(outcome='unknown; legacy report has no terminal trace')),last_recorded_state=last,final_window_samples=len(tail)),review_priorities=priorities,note='Different opponents, kits, latency and random damage confound comparisons. These observations are review leads, not proven death causes or automatic counterstrategies.')

def compare_reports(reports,excluded=None):
 # Input newest first as (filename, report). Never compare unfinished checkpoints.
 excluded=excluded or {}
 removed=[name for name,r in reports if name in excluded]
 rows=[(name,r) for name,r in reports if not r.get('in_progress') and name not in excluded]
 if not rows:return dict(excluded_reports=removed,note='No eligible completed reports remain')
 name,current=rows[0];prior=rows[1:];similar=[(n,r) for n,r in prior if current.get('kit') and r.get('kit')==current.get('kit')]
 selected=similar[0] if similar else prior[0] if prior else None
 result=comparison(current,selected[1] if selected else None);result.update(excluded_reports=removed,file=name,compared_to=selected[0] if selected else None,selection='most recent same known kit' if similar else 'most recent available; kit may be unknown')
 baseline=(similar if similar else prior)[:5];features_list=[features(r) for _,r in baseline]
 result['previous_match']=dict(file=prior[0][0],**comparison(current,prior[0][1])) if prior else None
 result['recent_baseline']=dict(files=[n for n,_ in baseline],medians={key:round(median(v[key] for v in features_list if type(v.get(key)) in (int,float)),3) for key in features(current) if any(type(v.get(key)) in (int,float) for v in features_list)})
 return result
