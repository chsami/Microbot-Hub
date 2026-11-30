"""Reject unlaid-out/off-panel spell points; never guess spell coordinates."""
def barrage_point_ready(data, spell='ice_barrage'):
    point=data.get(spell)
    if not isinstance(point,dict) or data.get('active_tab','magic')!='magic':return False
    x,y=point.get('x'),point.get('y');width=data.get('canvas_width',765);height=data.get('canvas_height',503)
    if data.get('resized') is True:
        panel=data.get('spell_panel')
        if data.get('layout_controls_version')!=1 or not isinstance(panel,dict):return False
        values=[x,y,width,height,panel.get('x'),panel.get('y'),panel.get('width'),panel.get('height')]
        if not all(type(v) is int for v in values):return False
        px,py,pw,ph=values[4:]
        return pw>0 and ph>0 and 0<=x<width and 0<=y<height and px<=x<px+pw and py<=y<py+ph
    return type(x) is int and type(y) is int and width-225<=x<width-6 and 200<=y<height-20


def healing_barrage(data, opener=False):
    """Do not force magic; choose blood only inside an existing magic attack."""
    if opener or data.get('blood_barrage_version')!=1:return 'ice_barrage'
    hp=data.get('my_hp',99)
    # Preserve emergency eating and enough freeze time for the next cast.
    if (40<hp<=75 and data.get('enemy_freeze_estimated_ticks',0)>=8
            and data.get('enemy_prayer')!='MAGIC' and not data.get('fog_danger')
            and data.get('phase')=='COMBAT'):
        return 'blood_barrage'
    return 'ice_barrage'
