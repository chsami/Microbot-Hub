"""Read-only local observation service. Never imports or calls the input client."""
import argparse,collections,hashlib,hmac,json,logging,logging.handlers,os,secrets,subprocess,sys,threading,time
from pathlib import Path
try:
 from .timing_review import TimingReview
 from .match_compare import compare_reports
 from .client_api import ApiSnapshotSource
except ImportError:
 from timing_review import TimingReview
 from match_compare import compare_reports
 from client_api import ApiSnapshotSource
from http.server import BaseHTTPRequestHandler,ThreadingHTTPServer
from urllib.request import Request,urlopen
ROOT=Path(__file__).resolve().parents[1]
FIELDS=('combat_spacing_version','river_approach_version','fog_crossing_near_rock','fog_crossing_far_rock','microbot_global_paused','competitive_entry_version','microbot_game_state','microbot_paused','microbot_pause_epoch','timestamp_ms','process_id','schema_version','game_tick','game_tick_ms','phase','name','valid','target_available','combat_engaged','lms_match_active','my_hp','my_prayer','weapon_name','spec_energy','match_kills','lms_points','self_freeze_ticks','enemy_freeze_estimated_ticks','enemy_distance','enemy_health_ratio','enemy_health_scale','enemy_style','enemy_attack_style','enemy_prayer','enemy_line_of_sight','attack_animation_tick','attack_animation_ms','attack_animation_id','attack_animation_target','attack_interval_ms','normal_attack_ready_tick','food_attack_ready_tick','fog_damage_recent','fog_danger','fog_origin','fog_destination','fog_distance','fog_route_status','fog_crossing','fog_near_rope','los_cover_status','los_run_enabled','menu_open','widget_selected','player_query_version','menu_action_evidence_version','locked_opponent','target_player_index')
TAGS=('[SWAP TIMING]','[ATTACK DETAIL]','[INPUT BLOCKED]','[SPEC CANCELLED]','[SPEC RETRY]','[CAST RECOVERY]','[RIVER','[FOG BLOCKED]','[FOG LOOP','[SESSION KILLS]','[MATCH REPORT]','[LOS PLAN]','[LOS HIDE]','[LOS EXPOSE]','[LOS RELEASE]')
def read_json(path):
 try:
  if path.stat().st_size>8_000_000:return None
  return json.loads(path.read_text(encoding='utf-8-sig'))
 except (OSError,ValueError):return None

def atomic_json(path,value):
 temp=path.with_suffix('.tmp');temp.write_text(json.dumps(value,ensure_ascii=True),encoding='utf-8');os.replace(temp,path)

class Observer:
 def __init__(self,root,source=None):
  # Reads GET /lms/state (read-only). Never calls the input route.
  self.source=source or ApiSnapshotSource()
  self.root=root;self.runtime=root/'runtime';self.runtime.mkdir(exist_ok=True)
  self.lock=threading.RLock();self.snapshot={};self.events=collections.deque(maxlen=150);self.metrics=collections.Counter()
  self.log_path=None;self.offset=0;self.last_report=None;self.last_alert={};self.started=time.time();self.timing=TimingReview();self.comparison={}
  self.logger=logging.getLogger('agent-bridge.'+str(id(self)));self.logger.setLevel(logging.INFO);self.logger.propagate=False
  handler=logging.handlers.RotatingFileHandler(self.runtime/'agent-history.jsonl',maxBytes=5_000_000,backupCount=2,encoding='utf-8');self.logger.addHandler(handler)
 def emit(self,kind,**fields):
  event=dict(timestamp_ms=int(time.time()*1000),kind=kind,**fields);self.events.append(event);self.logger.info(json.dumps(event));return event
 def sample(self):
  with self.lock:
   now=time.time();raw,age=self.source.read();raw=raw or {}
   fresh=age is not None and age<5 and bool(raw)
   previous=self.snapshot.get('client_connected')
   state={k:raw[k] for k in FIELDS if k in raw} if fresh else {}
   state.update(observed_at_ms=int(now*1000),client_connected=fresh,bridge_age_seconds=round(age,2) if age is not None else None,monitor_pid=os.getpid(),monitor_uptime_seconds=int(now-self.started))
   if fresh:
    state['player_menu_actions']=raw.get('player_menu_actions',[])[-10:]
    state['nearby_players']=raw.get('nearby_players',[])[:24]
   state['los_cover_pair_count']=len(raw.get('los_cover_pairs',[])) if fresh else 0
   if fresh:
    for field in ('inventory','equipment'):
     state[field]=[{k:item[k] for k in ('id','name','slot','quantity','equip_slot') if k in item} for item in raw.get(field,[])[:28] if isinstance(item,dict)]
    state['skills']={name:{k:value[k] for k in ('base','boosted') if k in value} for name,value in raw.get('skills',{}).items() if isinstance(value,dict)}
   status=read_json(self.runtime/'status.json') or {};model=status.get('model',{})
   state['controller_status']={k:model[k] for k in ('status','action','kills','points','food','energy','style','prayer') if k in model} if isinstance(model,dict) else None
   state['native_input_endpoint_present']=(self.runtime/'endpoint.json').exists() # No input token or input API calls.
   self.snapshot=state;self.metrics['samples']+=1
   if previous is not None and previous!=fresh:self.emit('client_connection',connected=fresh)
   self.read_log();self.read_report()
   if fresh and str(model.get('status','') if isinstance(model,dict) else '').lower() not in ('paused','stopped') and raw.get('phase')=='COMBAT' and raw.get('valid') is True and raw.get('my_hp',0)>0 and raw.get('self_freeze_ticks',0)==0:
    tick=raw.get('game_tick',0);attack=raw.get('attack_animation_tick',-1)
    if attack>=0 and tick-attack>=12 and now-self.last_alert.get('attack_gap',0)>30:
     self.last_alert['attack_gap']=now;self.emit('review_needed',reason='No observed attack for at least 12 ticks; check pause, obstruction and supplies before diagnosing',tick=tick,last_attack_tick=attack,target=raw.get('name'))
   atomic_json(self.runtime/'agent-snapshot.json',dict(snapshot=state,metrics=dict(self.metrics),timing=self.timing.summary(),events=list(self.events)[-30:]))
   if self.metrics['samples']%5==0:self.logger.info(json.dumps(dict(kind='sample',snapshot=state)))
 def read_log(self):
  paths=list((self.root/'controller/controller_logs').glob('microbot-*.log'));path=max(paths,key=lambda p:p.stat().st_mtime,default=None)
  if path is None:return
  if path!=self.log_path:self.timing=TimingReview();self.log_path=path;self.offset=max(0,path.stat().st_size-128000)
  if path.stat().st_size<self.offset:self.offset=0
  with path.open('rb') as f:
   f.seek(self.offset);chunk=f.read(256000);end=chunk.rfind(b'\n')
   if end<0:return
   self.offset+=end+1
  for line in chunk[:end+1].decode('utf-8',errors='replace').splitlines():
   self.timing.consume(line)
   if line.startswith(TAGS):
    tag=line.split(']',1)[0]+']';self.metrics[tag]+=1;self.emit('controller_event',log=path.name,message=line[:1800])
 def read_report(self):
  paths=list((self.root/'controller/fight_reports').glob('20*.json'));path=max(paths,key=lambda p:p.stat().st_mtime,default=None)
  if path is None or path==self.last_report:return
  data=read_json(path)
  if not data:return
  loaded=[(f.name,read_json(f)) for f in sorted(paths,key=lambda p:p.stat().st_mtime,reverse=True)[:21]]
  valid=[(name,data) for name,data in loaded if data]
  review_state=read_json(self.runtime/'agent-review-state.json') or {}
  excluded=review_state.get('excluded_from_strategy_inference',{})
  self.comparison=compare_reports(valid,excluded)
  reviews=self.root/'controller/match_reviews';reviews.mkdir(exist_ok=True)
  for index,(name,data) in enumerate(valid):
   target=reviews/name
   if name in excluded:atomic_json(target,dict(file=name,excluded_from_strategy_inference=True,reason=excluded[name]))
   else:atomic_json(target,compare_reports(valid[index:],excluded))
  for old in sorted(reviews.glob('20*.json'),key=lambda f:f.name,reverse=True)[100:]:old.unlink()
  atomic_json(self.runtime/'agent-match-comparison.json',self.comparison)
  self.last_report=path;self.emit('completed_report',file=path.name,attacks=data.get('attacks'),diagnostics=data.get('diagnostic_reasons'),actions=data.get('actions'))
 def payload(self,route):
  with self.lock:
   if route=='/health':return dict(ok=True,read_only=True,monitor_pid=os.getpid(),client_connected=self.snapshot.get('client_connected',False),last_sample_ms=self.snapshot.get('observed_at_ms'))
   if route=='/snapshot':return self.snapshot
   if route=='/events':return list(self.events)
   if route=='/metrics':return dict(self.metrics)
   if route=='/timing':return self.timing.summary()
   if route=='/comparisons':return self.comparison
   if route=='/reports/latest':return dict(file=self.last_report.name,data=read_json(self.last_report)) if self.last_report else {}
   return None

def request(route,root=ROOT):
 endpoint=read_json(root/'runtime/agent-endpoint.json')
 if not endpoint:raise RuntimeError('Agent monitor is not running')
 if route not in ('/health','/snapshot','/events','/metrics','/timing','/comparisons','/reports/latest'):raise ValueError('Unsupported read-only endpoint')
 req=Request('http://127.0.0.1:'+str(int(endpoint['port']))+route,headers={'Authorization':'Bearer '+endpoint['token']})
 with urlopen(req,timeout=3) as response:return json.load(response)

def ensure_running():
 try:
  if request('/health').get('ok'):return
 except Exception:pass
 python=Path(sys.executable).with_name('pythonw.exe');python=python if python.exists() else Path(sys.executable)
 subprocess.Popen([str(python),str(Path(__file__).resolve()),'serve'],cwd=str(ROOT),stdin=subprocess.DEVNULL,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL,creationflags=getattr(subprocess,'CREATE_NO_WINDOW',0))

def serve(root=ROOT):
 import msvcrt
 runtime=root/'runtime';runtime.mkdir(exist_ok=True)
 guard=(runtime/'agent-monitor.lock').open('a+b');guard.seek(0);guard.write(b'0');guard.flush();guard.seek(0)
 try:msvcrt.locking(guard.fileno(),msvcrt.LK_NBLCK,1)
 except OSError:return
 observer=Observer(root);token=secrets.token_urlsafe(32)
 class Handler(BaseHTTPRequestHandler):
  def log_message(self,*args):pass
  def do_GET(self):
   if not hmac.compare_digest(self.headers.get('Authorization',''),'Bearer '+token):self.send_error(401);return
   payload=observer.payload(self.path)
   if payload is None:self.send_error(404);return
   body=json.dumps(payload).encode();self.send_response(200);self.send_header('Content-Type','application/json');self.send_header('Cache-Control','no-store');self.send_header('Content-Length',str(len(body)));self.end_headers();self.wfile.write(body)
 server=ThreadingHTTPServer(('127.0.0.1',0),Handler)
 atomic_json(runtime/'agent-endpoint.json',dict(port=server.server_port,token=token,pid=os.getpid(),read_only=True))
 def poll():
  while True:
   try:observer.sample()
   except Exception as e:observer.logger.error(json.dumps(dict(kind='monitor_error',error=type(e).__name__)))
   time.sleep(1)
 threading.Thread(target=poll,daemon=True).start()
 try:server.serve_forever()
 finally:
  server.server_close();guard.close()

if __name__=='__main__':
 parser=argparse.ArgumentParser();parser.add_argument('command',choices=['serve','start','health','snapshot','events','metrics','timing','comparisons','report'],default='snapshot',nargs='?');args=parser.parse_args()
 if args.command=='serve':serve()
 elif args.command=='start':ensure_running();print('Monitor start requested; read-only, loopback only.')
 else:print(json.dumps(request('/reports/latest' if args.command=='report' else '/'+args.command),indent=2))
