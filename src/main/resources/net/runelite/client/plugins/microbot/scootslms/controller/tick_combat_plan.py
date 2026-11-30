"""One normal attack decision per observed attack cycle; no input or sleeps."""
from tick_scheduler import normal_ready_tick
from combat_rules import available_items, usable_weapon, weapon_style

class TickCombatPlan:
    def __init__(self):
        self.plan=None
        self.sequence=0
        self.last_event=None
        self.special_attempt_cycle=None
        self.last_launch_marker=None

    def reset(self):
        # A timeout may reset the decision without advancing the native tick.
        # Keep the last launch marker so replanning cannot duplicate that click.
        self.plan=None
        self.last_event=None
        self.special_attempt_cycle=None

    def reserve_special(self,data):
        cycle=(data.get('name'),data.get('attack_animation_tick',-1),data.get('attack_animation_ms',0))
        if self.special_attempt_cycle==cycle:return False
        self.special_attempt_cycle=cycle
        return True

    def select(self,data,chooser):
        tick=data.get('game_tick')
        if (data.get('tick_scheduler_version')!=1 or type(tick) is not int or tick<0
                or data.get('phase')!='COMBAT' or data.get('valid') is not True
                or data.get('target_available') is False or data.get('my_hp',0)<=0):
            self.reset();return None
        cycle=(data.get('name'),data.get('attack_animation_tick',-1),data.get('attack_animation_ms',0))
        plan=self.plan
        held=next((i for i in available_items(data) if plan and i.get('id')==plan['weapon_id']),None)
        if (not plan or plan['cycle']!=cycle or tick<plan['created_tick']
                or held is None or weapon_style(held) not in ('MELEE','RANGED','MAGIC') or not usable_weapon(data,held)):
            held=chooser(data)
            if held is None or weapon_style(held) not in ('MELEE','RANGED','MAGIC'):
                self.plan=None;return None
            self.sequence+=1
            plan=dict(id=self.sequence,cycle=cycle,target=data.get('name'),weapon_id=held['id'],
                      created_tick=tick,last_launch_tick=-1,prepared=False)
            self.plan=plan
        # Healing changes the deadline, not the chosen attack.
        self.refresh_deadline(data)
        return held

    def refresh_deadline(self,data):
        tick=data['game_tick']
        attack=data.get('attack_animation_tick',-1)
        ready=normal_ready_tick(data) if type(attack) is int and attack>=0 else self.plan.get('ready_tick',tick)
        self.plan['ready_tick']=max(ready,data.get('food_attack_ready_tick',data.get('food_ready_tick',0)))

    def can_launch(self,data,lead_ticks=1):
        return bool(self.plan and data['game_tick']>=self.plan['ready_tick']-max(1,min(2,lead_ticks))
                    and data['game_tick']!=self.plan['last_launch_tick']
                    and self.last_launch_marker!=(data.get('name'),data['game_tick']))

    def launched(self,data):
        self.plan['last_launch_tick']=data['game_tick']
        self.last_launch_marker=(data.get('name'),data['game_tick'])

    def event(self,stage,data,reason):
        plan=self.plan or {}
        event=dict(plan=plan.get('id'),stage=stage,tick=data.get('game_tick'),
                   ready_tick=plan.get('ready_tick'),target=data.get('name'),
                   weapon_id=plan.get('weapon_id'),attack_tick=data.get('attack_animation_tick'),reason=reason)
        event.update(weapon=data.get('weapon_name'),enemy_prayer=data.get('enemy_prayer'),
                     enemy_health_ratio=data.get('enemy_health_ratio'),enemy_health_scale=data.get('enemy_health_scale'),
                     own_hp=data.get('my_hp'),distance=data.get('enemy_distance'),frozen=data.get('self_freeze_ticks'))
        if stage=='LAUNCH' and plan.get('ready_tick') is not None:
            event['late_ticks']=max(0,data['game_tick']-plan['ready_tick'])
        if event==self.last_event:return None
        self.last_event=dict(event)
        return event
