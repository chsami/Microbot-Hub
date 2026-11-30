"""Bounded local stall evidence. No credentials, frame locals or game controls."""
import json, logging, logging.handlers, os, sys, threading, time
from pathlib import Path

class ConnectionDiagnostics:
    def __init__(self, path=None, clock=time.monotonic, wall=time.time, start=True):
        self.clock, self.wall = clock, wall
        self.active = {}; self.snapshot = {}; self.last_emit = {}; self.last_poll = clock()
        self.lock = threading.Lock(); self.started = False; self.start_enabled = start
        self.path = path or Path(__file__).resolve().parents[1]/'runtime/connection-diagnostics.jsonl'
        self.logger = None

    def emit(self, event, **fields):
        try:
            if self.logger is None:
                self.path.parent.mkdir(parents=True, exist_ok=True)
                self.logger = logging.getLogger('lms.connection.'+str(id(self)))
                self.logger.setLevel(logging.INFO); self.logger.propagate = False
                self.logger.addHandler(logging.handlers.RotatingFileHandler(self.path, maxBytes=2_000_000, backupCount=2, encoding='utf-8'))
            self.logger.info(json.dumps(dict(event=event, at_ms=int(self.wall()*1000), controller_pid=os.getpid(), **fields)))
        except Exception:
            pass # Diagnostics must never prevent heartbeat or combat.

    def stage(self, stage, route=None):
        try:
            ident=threading.get_ident(); now=self.clock()
            with self.lock:
                prior=self.active.get(ident)
                self.active[ident]=dict(stage=stage, route=route if route is not None else (prior.get('route') if prior else None), since=now, started=prior['started'] if prior else now)
                start=self.start_enabled and not self.started
                if start:self.started=True
            if start:threading.Thread(target=self.run, name='LMS-connection-diagnostics', daemon=True).start()
        except Exception:pass

    def finish(self, error=None):
        try:
            with self.lock:record=self.active.pop(threading.get_ident(),None)
            if record and self.clock()-record['started']>=.9:
                self.emit('request_recovered', duration_ms=round((self.clock()-record['started'])*1000), stage=record['stage'], route=record['route'], error_type=type(error).__name__ if error else None)
        except Exception:pass

    def observe(self, data):
        # Strict allowlist: never copy payloads, headers, tokens, names or chat.
        with self.lock:
            self.snapshot={k:data[k] for k in ('timestamp_ms','game_tick_ms','game_tick','process_id','microbot_game_state','microbot_paused','microbot_pause_epoch') if k in data}

    def poll(self):
        now=self.clock(); gap=now-self.last_poll; self.last_poll=now
        with self.lock:active={k:dict(v) for k,v in self.active.items()}; snapshot=dict(self.snapshot)
        if gap>1.5:self.emit('diagnostic_thread_gap', gap_ms=round(gap*1000), snapshot=snapshot)
        frames=sys._current_frames()
        for ident,record in active.items():
            if now-record['started']<.9 or now-self.last_emit.get(ident,-100)<5:continue
            self.last_emit[ident]=now
            stack=[]; frame=frames.get(ident)
            while frame is not None and len(stack)<16:
                stack.append(dict(file=Path(frame.f_code.co_filename).name, line=frame.f_lineno, function=frame.f_code.co_name));frame=frame.f_back
            self.emit('request_stalled', thread_id=ident, duration_ms=round((now-record['started'])*1000), stage_ms=round((now-record['since'])*1000), stage=record['stage'], route=record['route'], stack=stack, snapshot=snapshot)

    def run(self):
        while True:
            time.sleep(.25)
            try:self.poll()
            except Exception:pass

diagnostics=ConnectionDiagnostics()
