"""Local diagnostic tape. Never imports input APIs or evaluates combat policy."""
import gzip
import json
import queue
import threading
import time
from datetime import datetime, timezone
from pathlib import Path

SCHEMA = 1
# Explicit allowlist: no endpoint/authentication, chat, screen images or arbitrary payloads.
STATE_FIELDS = ('combat_spacing_version','river_approach_version','fog_route_status','fog_route_steps','timestamp_ms','process_id','game_tick','game_tick_ms','phase','valid',
 'lms_match_active','in_instance','name','target_available','combat_engaged',
 'my_hp','my_prayer','spec_energy','weapon_name','enemy_distance','enemy_health_ratio',
 'enemy_health_scale','enemy_prayer','enemy_attack_style','enemy_attack_age_ticks',
 'enemy_line_of_sight','self_freeze_ticks','enemy_freeze_estimated_ticks','fog_danger',
 'fog_damage_recent','los_cover_status','normal_attack_ready_tick','food_attack_ready_tick',
 'attack_animation_tick','attack_animation_id','attack_animation_ms','attack_animation_target',
 'attack_interval_ms','outgoing_damage_total','incoming_damage_total',
 'outgoing_hitsplats_total','outgoing_zero_hitsplats_total','microbot_paused','microbot_game_state')
EVENT_FIELDS = ('event','sequence','item_id','item','slot','kind','reason','target','tick',
 'attack_tick','ticks_remaining','timestamp_ms','process_id','observed_tick','elapsed_ms',
 'elapsed_ticks','ticks_remaining_at_observation','attack_interval_ms','plan_id','weapon_id',
 'style','ready_tick','late_ticks','lateness_ticks','remaining_ticks','cycle','status',
 'stage','plan','weapon','enemy_prayer','enemy_health_ratio','enemy_health_scale','own_hp','distance','frozen')

def safe_value(value):
    if value is None or isinstance(value,(bool,int,float)): return value
    if isinstance(value,str): return value[:160]
    if isinstance(value,(list,tuple)): return [safe_value(v) for v in value[:8]]
    return None

def state_row(data, activity, tracker):
    result={k:safe_value(data[k]) for k in STATE_FIELDS if k in data}
    for field in ('inventory','equipment'):
        result[field]=[{k:safe_value(item[k]) for k in ('id','name','quantity','slot','equip_slot') if k in item}
                       for item in data.get(field,[])[:28] if isinstance(item,dict)]
    result['skills']={str(k)[:32]:{n:safe_value(v[n]) for n in ('base','boosted') if n in v}
                      for k,v in data.get('skills',{}).items() if isinstance(v,dict)}
    result['activity']=str(activity)[:80]
    for field in ('self_tile','enemy_tile','fog_origin','fog_destination','fog_route_endpoint','fog_crossing_near_rock','fog_crossing_far_rock'):
        tile=data.get(field)
        if isinstance(tile,dict):result[field]={k:safe_value(tile[k]) for k in ('world_x','world_y','plane') if k in tile}
    result['attack_tracking']={k:safe_value(getattr(tracker,k,None))
                               for k in ('submitted','observed','unconfirmed','cancelled')}
    result['pending_attack']=bool(getattr(tracker,'pending',None))
    return result

class ReplayRecorder:
    def __init__(self, folder, build_id, capacity=512, max_bytes=16_000_000, keep=30):
        self.folder=Path(folder);self.build_id=build_id
        self.queue=queue.Queue(maxsize=capacity);self.max_bytes=max_bytes;self.keep=keep
        self.dropped=0;self.errors=0;self.closed=False;self.last_state=None
        self.worker=threading.Thread(target=self._run,name='lms-beta3-replay',daemon=True)
        self.worker.start()

    def emit(self, kind, payload):
        # Fail-open and nonblocking: even an unhealthy disk cannot hold the controller.
        try:
            if self.closed:return
            self.queue.put_nowait(dict(kind=kind,at_ms=int(time.time()*1000),payload=payload,
                                       dropped=self.dropped,writer_errors=self.errors))
        except queue.Full:self.dropped+=1
        except Exception:self.errors+=1

    def start(self):
        self.last_state=None
        self.emit('start',dict(schema=SCHEMA,build_id=self.build_id,
                  note='Sampled controller observations. Submissions, animations and damage are distinct; gaps are unknown.'))

    def observe(self,data,activity,tracker):
        try:
            row=state_row(data,activity,tracker)
            if row!=self.last_state:
                self.last_state=row;self.emit('state',row)
        except Exception:self.errors+=1

    def timing(self,family,event):
        try:self.emit('timing',dict(family=family,**{k:safe_value(event[k]) for k in EVENT_FIELDS if k in event}))
        except Exception:self.errors+=1

    def finish(self,reason,report):
        self.emit('end',dict(reason=str(reason)[:160],report=Path(report).name))

    def close(self):
        self.closed=True
        # Test/tool shutdown only; never called on the combat path.
        self.worker.join(timeout=3)

    def _run(self):
        output=None;size=0;limited=False
        try:
            while not self.closed or not self.queue.empty():
                try:row=self.queue.get(timeout=.1)
                except queue.Empty:continue
                try:
                    if row['kind']=='start':
                        if output:output.close()
                        self.folder.mkdir(parents=True,exist_ok=True)
                        name=datetime.now(timezone.utc).strftime('%Y%m%d-%H%M%S-%f')+'.jsonl.gz'
                        output=gzip.open(self.folder/name,'wt',encoding='utf-8');size=0;limited=False
                        for old in sorted(self.folder.glob('*.jsonl.gz'))[:-self.keep]:old.unlink()
                    if output:
                        if limited and row['kind']!='end':continue
                        text=json.dumps(row,ensure_ascii=True)+'\n'
                        if size+len(text)>self.max_bytes and row['kind']!='end':
                            text=json.dumps(dict(kind='limit',payload={'reason':'Tape size cap reached; remaining observations unavailable'}))+'\n'
                            limited=True
                        output.write(text);output.flush();size+=len(text)
                        if row['kind']=='end':output.close();output=None
                except Exception:
                    self.errors+=1
                    if output:
                        try:output.close()
                        except Exception:pass
                    output=None
                finally:self.queue.task_done()
        finally:
            if output:output.close()
