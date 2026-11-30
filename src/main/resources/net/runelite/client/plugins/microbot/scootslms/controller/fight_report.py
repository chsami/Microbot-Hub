"""Local per-match controller reports; no inferred damage or win/loss claims."""
from collections import defaultdict, deque
from contextlib import contextmanager
from datetime import datetime, timezone
from functools import wraps
from pathlib import Path
import json
import hashlib
import re
from live_inventory import FOOD_NAMES
from timing_review import TimingReview
from replay_recording import ReplayRecorder
import time


class FightReport:
    def __init__(self,folder,clock=time.monotonic):
        self.folder=Path(folder)
        self.clock=clock
        self.active=False
        self.replay=None
        self.replay_errors=0
        self.last_checkpoint=-100
        self.category='Between actions'
        self.last=self.clock()
        self.latest='No completed match yet'
        self.damage=None
        self.damage_baseline={}
        sources=sorted(Path(__file__).parent.glob('*.py'))
        self.loaded_build_id=hashlib.sha256(b''.join(f.name.encode()+f.read_bytes() for f in sources)).hexdigest()[:16]

    def replay_event(self,method,*args):
        try:
            if self.replay is None:
                if method!='start':return
                self.replay=ReplayRecorder(self.folder.parent/'replays',self.loaded_build_id)
            getattr(self.replay,method)(*args)
        except Exception:
            self.replay_errors+=1

    def settle(self):
        now=self.clock()
        if self.active: self.seconds[self.category]+=max(0,now-self.last)
        self.last=now

    def set_activity(self,category):
        self.settle()
        self.category=category

    @contextmanager
    def activity(self,category):
        previous=self.category
        self.set_activity(category)
        try: yield
        finally: self.set_activity(previous)

    def observe(self,data,tracker):
        if data.get('lms_match_active') is True and not self.active:
            self.active=True
            self.replay_event('start')
            self.last_checkpoint=-100
            self.seconds=defaultdict(float)
            self.counts=defaultdict(int)
            self.opponents=set()
            self.attack_details=[]
            self.diagnostic_reasons=defaultdict(int)
            self.diagnostics_omitted=0
            self.started=datetime.now(timezone.utc).isoformat()
            self.baseline={key:getattr(tracker,key) for key in ('submitted','observed','unconfirmed','cancelled')}
            self.last=self.clock()
            fields=('outgoing_damage_total','outgoing_hitsplats_total','outgoing_zero_hitsplats_total','incoming_damage_total')
            self.damage_baseline={key:data[key] for key in fields if type(data.get(key)) is int and data[key]>=0}
            self.damage=None
            self.terminal_window=deque(maxlen=60);self.terminal_tick=None;self.death_observed=False;self.kit=None;self.match_kills_observed=None
            self.timing_review=TimingReview();self.timing_events=deque(maxlen=300);self.timing_record_errors=0
        if self.active:
            self.replay_event('observe',data,self.category,tracker)
            if data.get('in_instance') is not False:
                self.record_state(data)

            if data.get('combat_damage_version')==1 and len(self.damage_baseline)==4:
                self.damage={key:max(0,data.get(key,baseline)-baseline) for key,baseline in self.damage_baseline.items()}
            name=data.get('name')
            if name and name!='None': self.opponents.add(name)
            if data.get('lms_match_active') is False and data.get('in_instance') is False:
                return self.finish(tracker,'Returned to lobby')
        return None

    def record_state(self,data):
        tick=data.get('game_tick')
        if tick is None or tick==self.terminal_tick:return
        self.terminal_tick=tick
        kills=data.get('match_kills')
        if type(kills) is int:self.match_kills_observed=max(self.match_kills_observed or 0,kills)
        hp=data.get('my_hp');self.death_observed=self.death_observed or (type(hp) is int and hp<=0)
        defence=data.get('skills',{}).get('defence',{}).get('base')
        if type(defence) is int:self.kit='1 def' if defence<=1 else 'zerker' if defence<=45 else 'max/med'
        items=data.get('inventory');food=brews=None
        if isinstance(items,list):
            food=sum(i.get('quantity',0) for i in items if str(i.get('name','')).lower() in FOOD_NAMES)
            brews=sum(int(m.group(1))*i.get('quantity',0) for i in items if (m:=re.search(r'^saradomin brew\((\d)\)$',str(i.get('name','')).lower())))
        fields=('game_tick','phase','my_hp','my_prayer','weapon_name','spec_energy','name','enemy_distance','enemy_health_ratio','enemy_health_scale','enemy_attack_style','enemy_attack_age_ticks','enemy_prayer','enemy_line_of_sight','self_freeze_ticks','enemy_freeze_estimated_ticks','fog_danger','fog_damage_recent','attack_animation_tick','attack_interval_ms','normal_attack_ready_tick','food_attack_ready_tick','locked_opponent','target_player_index','player_query_version','menu_action_evidence_version')
        row={k:data[k] for k in fields if k in data};row.update(food_remaining=food,brew_doses_remaining=brews,activity=self.category,equipment=[{k:i[k] for k in ('id','name','equip_slot') if k in i} for i in data.get('equipment',[])])
        row['skills']={name:{k:value[k] for k in ('base','boosted') if k in value} for name,value in data.get('skills',{}).items() if isinstance(value,dict)}
        row['player_menu_actions']=data.get('player_menu_actions',[])[-3:]
        row['nearby_players']=data.get('nearby_players',[])[:12]
        self.terminal_window.append(row)

    def record_timing(self,kind,event):
        if not self.active:return
        self.replay_event('timing',kind,event)
        try:
            self.timing_events.append(dict(event,event_family=kind))
            self.timing_review.consume(('MARKER' if kind not in ('swap','tick') else '[SWAP TIMING]' if kind=='swap' else '[TICK ENGINE]')+' '+json.dumps(event))
        except Exception as exc:
            # Recording is diagnostic; it must never interrupt combat or equipment observation.
            self.timing_record_errors=getattr(self,'timing_record_errors',0)+1
            self.last_timing_error=type(exc).__name__

    def record_attack_detail(self,detail):
        if not self.active or not detail: return
        self.diagnostic_reasons[detail['reason']]+=1
        if len(self.attack_details)<100: self.attack_details.append(detail)
        else: self.diagnostics_omitted+=1

    def finish(self,tracker,reason,checkpoint=False):
        if not self.active: return None
        self.settle()
        attacks={key:max(0,getattr(tracker,key)-value) for key,value in self.baseline.items()}
        active_time=sum(value for key,value in self.seconds.items() if key!='Paused')
        rows=sorted(((key,value) for key,value in self.seconds.items() if key!='Paused'),key=lambda row:row[1],reverse=True)
        self.latest=f"{attacks['observed']} attack animations observed | {attacks['unconfirmed']} unconfirmed"
        payload=dict(started_utc=self.started,end_reason=reason,in_progress=checkpoint,opponents=sorted(self.opponents),
                     controller_seconds=dict(self.seconds),actions=dict(self.counts),attacks=attacks,
                     attack_diagnostics=self.attack_details,diagnostic_reasons=dict(self.diagnostic_reasons),
                     diagnostics_omitted=self.diagnostics_omitted,pending_attack_at_end=bool(tracker.pending),
                     damage=self.damage,
                     report_schema_version=2,replay_recording=dict(schema=1,hook_errors=self.replay_errors,dropped_rows=getattr(self.replay,"dropped",0),writer_errors=getattr(self.replay,"errors",0)),loaded_build_id=self.loaded_build_id,kit=self.kit,match_kills_observed=self.match_kills_observed,
                     outcome_evidence=dict(death_observed=self.death_observed,outcome='death observed' if self.death_observed else 'unknown; returned to lobby does not prove loss'),
                     terminal_window=list(self.terminal_window),timing_summary=self.timing_review.summary(),timing_events=list(self.timing_events),timing_record_errors=self.timing_record_errors,
                     note='Timing and observed hitsplat evidence. Between actions includes cooldowns and polling. Animations do not confirm damage. Hitsplat totals exclude unsupported types and untracked targets. No win/loss inferred.')
        self.folder.mkdir(parents=True,exist_ok=True)
        name='current-fight' if checkpoint else datetime.now(timezone.utc).strftime('%Y%m%d-%H%M%S-%f')
        base=self.folder/name
        self.write_atomic(base.with_suffix('.json'),json.dumps(payload,indent=2))
        lines=['LMS match report',reason,'',f"Active controller time: {active_time:.1f}s",
               f"Attack clicks tracked: {attacks['submitted']}",f"Attack animations observed: {attacks['observed']}",
               f"Unconfirmed attempts: {attacks['unconfirmed']}",f"Cancelled waits: {attacks['cancelled']}",
               f"Food consumed: {self.counts['Food consumed']}",f"Brew doses observed: {self.counts['Brew doses']}",f"Potion doses observed: {self.counts['Potion doses']}",
               '', 'Time by activity (exclusive):']
        lines.extend(f'{key}: {value:.1f}s' for key,value in rows)
        if self.damage is not None:
            lines.extend(['','Observed hitsplat evidence:',
                          f"Own direct damage on locked opponents: {self.damage['outgoing_damage_total']}",
                          f"Own hitsplats on locked opponents: {self.damage['outgoing_hitsplats_total']}",
                          f"Own zero hitsplats: {self.damage['outgoing_zero_hitsplats_total']}",
                          f"Direct damage received: {self.damage['incoming_damage_total']}",
                          'Native hitsplat types only; excludes untracked targets, poison and healing. Received damage is not attributed to a specific attacker.'])
        lines.extend(['',f"Additional overlap attack animations observed: {self.counts['Overlap attack animations']}",
                      'Overlap queue clicks are separate from tracked submissions; animations do not prove damage.'])
        lines.extend(['','Attack diagnostic evidence (not proven causes):'])
        lines.extend(f'{key}: {value}' for key,value in self.diagnostic_reasons.items())
        lines.extend(['Full before/after snapshots and bounded timelines are in the matching JSON report.', '',payload['note']])
        self.write_atomic(base.with_suffix('.txt'),'\n'.join(lines)+'\n')
        if not checkpoint:
            self.replay_event('finish',reason,base.with_suffix('.json'))
            self.active=False
        return base.with_suffix('.txt')

    @staticmethod
    def write_atomic(path,text):
        temporary=path.with_suffix(path.suffix+'.tmp')
        temporary.write_text(text,encoding='utf-8')
        temporary.replace(path)

    def checkpoint(self,tracker):
        if not self.active or self.clock()-self.last_checkpoint<15:return None
        saved=self.finish(tracker,'In-progress checkpoint; match not complete',checkpoint=True)
        self.last_checkpoint=self.clock()
        return saved


def instrument(function,report,state,category,count=None):
    @wraps(function)
    def wrapped(*args,**kwargs):
        old=(state.get('hud_activity'),state.get('hud_activity_at'))
        started=time.monotonic()
        state['hud_activity']=category
        state['hud_activity_at']=started
        with report.activity(category):
            result=function(*args,**kwargs)
        if time.monotonic()-started<0.03 and result is not True:
            state['hud_activity'],state['hud_activity_at']=old
        if count and result is True and report.active: report.counts[count]+=1
        return result
    return wrapped
