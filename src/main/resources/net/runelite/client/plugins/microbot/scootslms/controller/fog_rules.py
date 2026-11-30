"""Navigation only from a live LMS coordinate hint, never screen-arrow guesses."""

def plausible_destination(data):
    goal,origin=data.get('fog_destination'),data.get('fog_origin')
    if not isinstance(goal,dict) or not isinstance(origin,dict): return False
    keys=('world_x','world_y','plane')
    if any(type(tile.get(key)) is not int for tile in (goal,origin) for key in keys): return False
    if goal['plane']!=origin['plane']: return False
    actual=max(abs(goal['world_x']-origin['world_x']),abs(goal['world_y']-origin['world_y']))
    return 3<actual<=128 and actual==data.get('fog_distance')


def damaging_fog(data):
    return data.get('lms_match_active') is True and (data.get('fog_damage_recent') is True or data.get('fog_danger') is True)


def fog_needed(data):
    return (data.get('fog_version')==8 and data.get('lms_match_active') is True
            and ((data.get('phase') in ('LOOTING','NAVIGATING') and data.get('combat_engaged') is False)
                 or (data.get('phase')=='COMBAT' and damaging_fog(data)))
            and isinstance(data.get('fog_destination'),dict) and 3<data.get('fog_distance',0)<=128
            and plausible_destination(data))


def tile_key(tile):
    return (tile.get('world_x'),tile.get('world_y'),tile.get('plane'))


def destination_shifted(first,second,tolerance=16):
    return (first.get('plane')!=second.get('plane')
            or max(abs(first.get('world_x',0)-second.get('world_x',0)),
                   abs(first.get('world_y',0)-second.get('world_y',0)))>tolerance)


def fog_step(data,excluded=()):
    if not fog_needed(data) or data.get('self_freeze_ticks',1)>0: return None
    candidates=data.get('fog_waypoints')
    if not isinstance(candidates,list):candidates=[data.get('fog_step')]
    return next((tile for tile in reversed(candidates) if isinstance(tile,dict)
                 and tile.get('surface')=='minimap' and tile_key(tile) not in excluded),None)


def fog_context_valid(data,goal,origin,step,menu=False):
    if not fog_needed(data) or data.get('self_freeze_ticks',1)>0: return False
    if data.get('fog_destination')!=goal or data.get('fog_origin')!=origin: return False
    candidates=data.get('fog_waypoints')
    if not isinstance(candidates,list):candidates=[data.get('fog_step')]
    if step.get('surface')!='minimap' or data.get('menu_open') or data.get('widget_selected') or data.get('ice_barrage_selected'):return False
    keys=('world_x','world_y','plane','scene_x','scene_y','x','y','surface')
    if not any(isinstance(current,dict) and all(current.get(k)==step.get(k) for k in keys) for current in candidates):return False
    if menu:
        entry=data.get('walk_menu')
        if not isinstance(entry,dict) or any(entry.get(k)!=step.get(k) for k in ('scene_x','scene_y')): return False
    return True


class FogRecovery:
    def __init__(self):self.reset()
    def reset(self):
        self.goal=None;self.position=None;self.blocked={};self.failures=0;self.retry_after=0
        self.camera_attempts=0;self.last_camera=-100
        self.walk_history=[];self.loop_origin=None
        self.loop_since=None;self.loop_retries=0;self.last_now=0
    def observe(self,goal,position,now):
        if self.goal is None or destination_shifted(self.goal,goal,32):
            self.reset();self.goal=goal
        if self.loop_origin is not None:
            def goal_distance(tile):
                return max(abs(tile['world_x']-goal['world_x']),abs(tile['world_y']-goal['world_y']))
            # Moving away from the loop anchor is not enough: the reverse leg
            # of an oscillation also moves. Only real goal progress clears it.
            if goal_distance(position)+4<goal_distance(self.loop_origin):
                self.walk_history=[];self.loop_origin=None;self.loop_since=None
        self.last_now=now
        if self.position!=position:
            self.position=position;self.failures=0;self.retry_after=0;self.camera_attempts=0
        self.blocked={key:expiry for key,expiry in self.blocked.items() if expiry>now}
        self.walk_history=[(key,stamp) for key,stamp in self.walk_history if now-stamp<90]
    def walk_would_repeat(self,step,origin):
        if sum(key==tile_key(step) for key,stamp in self.walk_history)>=2:
            if self.loop_origin is None:self.loop_since=self.last_now
            self.loop_origin=origin
        return self.loop_origin is not None
    def recover_loop(self,now):
        if self.loop_origin is None or self.loop_since is None or now-self.loop_since<3 or self.loop_retries>=2:return False
        for key,stamp in self.walk_history:
            if sum(candidate==key for candidate,_ in self.walk_history)>=2:self.blocked[key]=now+30
        self.walk_history=[];self.loop_origin=None;self.loop_since=None
        self.loop_retries+=1;self.retry_after=now+0.5
        return True
    def record_walk(self,step,now):self.walk_history.append((tile_key(step),now))
    def failed(self,step,now):
        self.blocked[tile_key(step)]=now+30
        self.failures+=1
        self.retry_after=now+min(15,2**self.failures)
    def can_walk(self,now):return self.failures<4 and now>=self.retry_after
    def camera_available(self,now):return self.camera_attempts<4 and now-self.last_camera>=1
    def camera_sent(self,now):self.camera_attempts+=1;self.last_camera=now


def waypoint_reached(position, waypoint):
    # Adjacent is not arrival: accepting a one-tile remainder can repeatedly
    # acknowledge an unmoved position and trip the loop guard.
    return (isinstance(position,dict) and isinstance(waypoint,dict)
            and all(type(position.get(k)) is int and position[k]==waypoint.get(k)
                    for k in ('world_x','world_y','plane')))


def waypoint_short_arrival(data,pending,now):
    """A completed minimap walk may stop one tile short; never credit no movement."""
    here=data.get('fog_origin');start=pending.get('origin');step=pending.get('step')
    if not all(isinstance(t,dict) and all(type(t.get(k)) is int for k in ('world_x','world_y','plane')) for t in (here,start,step)):
        return False
    if here['plane']!=start['plane'] or here['plane']!=step['plane']:return False
    if data.get('fog_client_destination') is not None:return False
    distance=lambda a,b:max(abs(a['world_x']-b['world_x']),abs(a['world_y']-b['world_y']))
    return (distance(here,step)<=1 and distance(here,start)>=2
            and now-pending.get('last_progress',now)>=0.6)
