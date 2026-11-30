"""Readable overlay, independent of controller input."""
import time
PHASES={'COUNTDOWN':'Getting ready','COMBAT':'In combat','LOOTING':'Checking chest loot','NAVIGATING':'Heading to safety','REQUEUE':'Entering next match','SEARCHING':'Finding an opponent','WAITING':'Waiting for a match'}
STYLES={'MAGIC':'Magic','RANGED':'Ranged','MELEE':'Melee','SPEC':'Special','NONE':'None'}

def view_model(state,now=None):
    now=time.monotonic() if now is None else now
    paused=state.get('paused',True)
    fresh=now-state.get('hud_observed_at',-100)<2
    blocked=now-state.get('hud_blocked_at',-100)<1.5
    status='Paused' if paused else ('Waiting' if not fresh else 'Recovering' if blocked and state.get('phase')=='COMBAT' else 'Waiting' if blocked else 'Running')
    action=PHASES.get(state.get('phase'),'Waiting for a match')
    if now-(state.get('hud_activity_at') or -100)<1.3: action=state.get('hud_activity',action)
    if state.get('hud_frozen') and state.get('phase')=='COMBAT' and now-(state.get('hud_activity_at') or -100)>=1.3:
        action='Frozen; cannot move'
    if paused: action='Resume Microbot global scripts (amber play)' if state.get('microbot_global_paused') else 'Press F8 to resume'
    elif not fresh: action='Waiting for fresh game data'
    elif blocked: action=state.get('hud_notice','Waiting for the game')
    name=state.get('hud_opponent_name',state.get('target_name'))
    if not name or name=='None': name='No opponent selected'
    ratio=state.get('hud_enemy_health_ratio');scale=state.get('hud_enemy_health_scale')
    known=(fresh and name!='No opponent selected' and isinstance(ratio,(int,float))
           and isinstance(scale,(int,float)) and ratio>=0 and scale>0)
    health=max(0,min(1,ratio/scale)) if known else 0
    points=state.get('hud_points')
    points_known=type(points) is int and points>=0
    return dict(overlay_upgrades=state.get('hud_overlay_upgrades',[]) if fresh and not paused else [],tick_timing=state.get('hud_tick_timing','Waiting for tick bridge'),kills=str(state.get('session_kills',0)),points=f'{points:,}' if points_known else '--',points_stale=points_known and not state.get('hud_points_verified',False),status=status,action=action,opponent=name[:28],hp=f'~{round(health*100)}%' if known else '--',health=health,style=STYLES.get(state.get('my_style'),'None'),prayer=STYLES.get(state.get('active_protection_prayer'),'None'),food=str(state.get('hud_food','--')),energy=str(state.get('hud_energy','--'))+'%',report=state.get('hud_report','Your report appears after a match'))

def publish_status(state,path=None,now_ms=None):
    """Publish display-only state for the RuneLite overlay, never game commands."""
    import json
    import os
    from pathlib import Path
    path=Path(path) if path is not None else Path(__file__).resolve().parents[1]/'runtime'/'status.json'
    path.parent.mkdir(parents=True,exist_ok=True)
    payload=dict(version=1,timestamp_ms=int(time.time()*1000) if now_ms is None else now_ms,
                 process_id=state.get('hud_process_id'),model=view_model(dict(state)))
    temporary=path.with_suffix('.tmp')
    temporary.write_text(json.dumps(payload),encoding='utf-8')
    os.replace(temporary,path)


def run_status_publisher(state):
    while True:
        try:publish_status(state)
        except (OSError,RuntimeError):pass  # Retry next refresh; never block combat.
        time.sleep(0.2)
