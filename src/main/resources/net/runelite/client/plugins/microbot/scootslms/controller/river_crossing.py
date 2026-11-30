from fog_rules import damaging_fog
"""Verified LMS crossing object, separate from ordinary minimap walking."""
def crossing_candidate(data):
    if (data.get('crossing_version')!=1 or (data.get('phase') not in ('NAVIGATING','LOOTING') and not (data.get('phase')=='COMBAT' and damaging_fog(data)))
            or data.get('lms_match_active') is not True or (data.get('combat_engaged') is not False and not damaging_fog(data))
            or data.get('self_freeze_ticks',1)>0 or data.get('menu_open')
            or (data.get('fog_route_status')!='blocked' and data.get('fog_crossing_shortcut') is not True)):return None
    rock=data.get('fog_crossing')
    if not isinstance(rock,dict) or rock.get('id')!=29102 or rock.get('action')!='Cross-to':return None
    if any(type(rock.get(k)) is not int for k in ('world_x','world_y','plane','scene_x','scene_y')):return None
    return rock

def crossing_key(rock,goal):
    return tuple(rock[k] for k in ('id','scene_x','scene_y','world_x','world_y','plane'))+tuple(goal[k] for k in ('world_x','world_y','plane'))

def crossing_finished(pending,data):
    at=data.get('fog_origin');rock=pending['rock'];start=pending['origin']
    if not isinstance(at,dict) or at.get('plane')!=rock['plane']:return False
    moved=max(abs(at['world_x']-start['world_x']),abs(at['world_y']-start['world_y']))
    remaining=max(abs(at['world_x']-rock['world_x']),abs(at['world_y']-rock['world_y']))
    return moved>=4 and remaining<=3 and data.get('fog_route_status') in ('complete','arrival area','frontier','partial reachable','remembered route','committed route')
