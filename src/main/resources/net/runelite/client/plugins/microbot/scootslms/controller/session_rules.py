"""Competitive-only re-entry and visibility-oriented camera choices."""
COMPETITIVE_BARRIER=39640


def choose_barrier(data):
    barrier=data.get('competitive_barrier')
    if (data.get('travel_version')!=2 or data.get('phase')!='REQUEUE' or data.get('in_instance') is not False
            or not isinstance(barrier,dict) or barrier.get('id')!=COMPETITIVE_BARRIER
            or barrier.get('action','').lower()!='pass-through' or barrier.get('distance',99)>12):
        return None
    return barrier


def barrier_context_valid(data, expected, menu=False, hover=False):
    current=choose_barrier(data)
    keys=('id','scene_x','scene_y')
    if current is None or not all(current.get(key)==expected.get(key) for key in keys):
        return False
    if menu or hover:
        entry=data.get('barrier_menu' if menu else 'barrier_hover')
        return (isinstance(entry,dict) and entry.get('id')==expected.get('id')
                and str(entry.get('action','')).strip().lower()=='pass-through'
                and expected['scene_x']<=entry.get('scene_x',-1)<=expected.get('scene_max_x',expected['scene_x'])
                and expected['scene_y']<=entry.get('scene_y',-1)<=expected.get('scene_max_y',expected['scene_y']))
    return True


def camera_direction(data):
    if (data.get('camera_version')!=1 or data.get('phase')!='COMBAT' or data.get('target_available') is False or data.get('menu_open')
            or data.get('ice_barrage_selected') or data.get('spec_enabled') or data.get('name') in (None,'None')):
        return None
    x,y=data.get('x'),data.get('y')
    if type(x) not in (int,float) or type(y) not in (int,float):
        return None
    if data.get('valid') is False and x==-1 and y==-1:
        return 'up' if data.get('camera_pitch',0)<300 else 'right' 
    vx,vy=data.get('viewport_x',0),data.get('viewport_y',0)
    width,height=data.get('viewport_width',0),data.get('viewport_height',0)
    if width<=0 or height<=0:
        return None
    # Follow inside a central dead zone to avoid chasing every projected pixel.
    if x<vx+width*0.36:
        return 'left'
    if x>vx+width*0.64:
        return 'right'
    if y<vy+height*0.28 and data.get('camera_pitch',0)<370:
        return 'up'
    if y>vy+height*0.65 and data.get('camera_pitch',0)>170:
        return 'down'
    return None


def reset_requeue_after_resume(data,state):
    if not state.get('resume_requeue_check'): return False
    if data.get('in_instance') is True:
        state.pop('resume_requeue_check',None)
        return False
    if data.get('phase')!='REQUEUE' or data.get('in_instance') is not False:
        return False
    origin=state.get('requeue_origin')
    state.pop('resume_requeue_check',None)
    if data.get('reentry_version')!=1 or not isinstance(origin,dict): return False
    if origin not in data.get('lobby_reachable',[]): return False
    state['requeue_sent']=False
    state['requeue_attempts']=0
    state['requeue_turns']=0
    state['requeue_backoff_until']=0
    return True


def recovery_camera_direction(data,attempt):
    # Lift the view first, then sweep consistently instead of alternating sides.
    if data.get('camera_pitch',0)<300:return 'up'
    return 'right'


def entry_still_outside(data,state,now):
    origin=state.get('requeue_origin')
    submitted=state.get('requeue_submitted_at')
    return (submitted is not None and now-submitted>=8 and isinstance(origin,dict)
            and data.get('phase')=='REQUEUE' and data.get('in_instance') is False
            and data.get('reentry_version')==1 and origin in data.get('lobby_reachable',[]))
