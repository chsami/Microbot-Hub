"""Opt-in positioning rules. Opponent freeze timers are estimates, not proof."""
from tick_scheduler import remaining_ticks


def distance(a, b):
    return max(abs(a['world_x']-b['world_x']), abs(a['world_y']-b['world_y']))


def movement_plan(data, now, last_attack, style):
    if (data.get('movement_version') != 3 or data.get('phase') != 'COMBAT'
            or data.get('valid') is not True or data.get('self_freeze_ticks',1) > 0
            or data.get('widget_selected') or data.get('ice_barrage_selected') or data.get('blood_barrage_selected') or data.get('spec_enabled')):
        return None
    own, enemy = data.get('self_tile'), data.get('enemy_tile')
    candidates = data.get('walk_tiles', [])
    if not isinstance(own,dict) or not isinstance(enemy,dict) or own.get('plane') != enemy.get('plane'):
        return None
    animation_time=data.get('attack_animation_ms',0)/1000
    observed_attack=(animation_time>0 and data.get('attack_animation_target')==data.get('name')
                     and 0<=now-animation_time<5)
    anchor=animation_time if observed_attack else last_attack
    interval=max(1.2,min(4.8,data.get('attack_interval_ms',2400)/1000))
    elapsed=now-anchor
    if observed_attack and data.get('tick_scheduler_version')==1:
        elapsed=max(0,data.get('game_tick',0)-data.get('attack_animation_tick',0))*0.6
    ready = not observed_attack or elapsed >= interval-0.12
    if distance(own,enemy)==0:
        if data.get('enemy_freeze_estimated_ticks',0)>=5 and observed_attack and not ready:
            return {'action':'hold','reason':'Under estimated-frozen opponent; waiting for attack interval'}
        return {'action':'attack','reason':'Attack opponent directly from under; use normal game pathing'}
    if data.get('enemy_freeze_estimated_ticks',0)>=5:
        if distance(own,enemy)<=3 and not ready and observed_attack and elapsed>=0.12:
            remaining=interval-elapsed
            toward=[tile for tile in candidates if distance(tile,enemy)==0 and tile.get('path_steps',1)<=3
                    and remaining>=0.6*tile.get('path_steps',1)+0.45
                    and data['enemy_freeze_estimated_ticks']>=max(5,tile.get('path_steps',1)+3)]
            if toward:
                return {'action':'walk','tile':min(toward,key=lambda tile:(distance(tile,enemy),tile.get('path_steps',1))),
                        'reason':'Return under after observed attack','requires_freeze':True}
        # If under/cover is unavailable, lateral movement may still preserve
        # exactly the same range rather than spacing away from the freeze.
    if (data.get('combat_spacing_version')==1 and observed_attack and elapsed>=0.12
            and (remaining_ticks(data) or 0)>=3 and data.get('my_hp',0)>45
            and not data.get('fog_danger') and not data.get('fog_damage_recent')):
        lateral=[t for t in candidates if spacing_tile(data,t,style)]
        if lateral:
            # Alternate the preferred side by observed attack cycle, not by
            # polling frame. At most one move is submitted per attack below.
            side=1 if data.get('attack_animation_tick',0)%2 else -1
            tile=min(lateral,key=lambda t:(-side*(t['world_x']-own['world_x']),t['world_y']))
            return dict(action='walk',tile=tile,reason='Reposition during observed attack recovery',requires_freeze=False)
    return None


def spacing_tile(data,tile,style):
    own,enemy=data['self_tile'],data['enemy_tile']
    if (tile.get('plane')!=own.get('plane') or distance(own,tile)!=1
            or tile.get('path_steps',1)!=1 or tile.get('enemy_line_of_sight') is not True
            or distance(tile,enemy)!=distance(own,enemy) or distance(tile,enemy)==0):return False
    return style in ('RANGED','MAGIC') or (style=='MELEE' and
            abs(tile['world_x']-enemy['world_x'])+abs(tile['world_y']-enemy['world_y'])==1)


def move_still_valid(data, planned):
    if planned.get('requires_freeze') and any(planned['tile'].get(k)!=data.get('enemy_tile',{}).get(k) for k in ('world_x','world_y','plane')):return False
    if (data.get('movement_version')!=3 or data.get('phase')!='COMBAT' or data.get('valid') is not True
            or data.get('self_freeze_ticks',1)>0 or data.get('name')!=planned['target']
            or data.get('widget_selected') or data.get('ice_barrage_selected') or data.get('blood_barrage_selected') or data.get('spec_enabled')
            or data.get('self_tile')!=planned['origin'] or data.get('enemy_tile')!=planned['enemy']):
        return False
    if planned['requires_freeze'] and data.get('enemy_freeze_estimated_ticks',0)<max(5,planned['tile'].get('path_steps',1)+3):
        return False
    if not planned['requires_freeze']:
        from combat_rules import weapon_style
        if (data.get('combat_spacing_version')!=1 or (remaining_ticks(data) or 0)<3
                or data.get('my_hp',0)<=45 or data.get('fog_danger') or data.get('fog_damage_recent')
                or not spacing_tile(data,planned['tile'],weapon_style(dict(name=data.get('weapon_name',''))))):return False
    keys=('world_x','world_y','plane','scene_x','scene_y')
    return any(all(tile.get(key)==planned['tile'].get(key) for key in keys)
               and (planned['requires_freeze'] or tile.get('enemy_line_of_sight') is True) for tile in data.get('walk_tiles',[]))


def walk_menu_matches(data, tile):
    entry=data.get('walk_menu')
    return isinstance(entry,dict) and entry.get('scene_x')==tile['scene_x'] and entry.get('scene_y')==tile['scene_y']


def menu_escape_point(data):
    bounds=data.get('menu_bounds')
    if not isinstance(bounds,dict):
        return None
    width,height=data.get('canvas_width',0),data.get('canvas_height',0)
    x,y,w,h=(bounds.get(key,0) for key in ('x','y','width','height'))
    if w<=0 or h<=0:
        return None
    # Hover only, never click. Stay clear of menu's own mouse-exit tolerance.
    for px,py in ((width//2,height-16),(16,height//2),(width-16,height//2),(width//2,16)):
        if 0<px<width and 0<py<height and not (x-16<=px<=x+w+16 and y-16<=py<=y+h+16):
            return {'x':px,'y':py}
    return None
