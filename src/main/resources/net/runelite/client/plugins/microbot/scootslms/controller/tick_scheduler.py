"""Experimental game-tick scheduling. No game input or invented hit confirmation."""
import math


def launch_block_reason(data,plan,lead_ticks=1):
    """Revalidate a prepared decision against the final pre-click observation."""
    cycle=(data.get('name'),data.get('attack_animation_tick',-1),data.get('attack_animation_ms',0))
    if cycle!=plan.get('cycle'):
        return 'Observed attack cycle changed before launch; replan'
    if data.get('cover_food_pending'):
        return 'Food confirmation pending before launch'
    remaining=remaining_ticks(data)
    if remaining is None or remaining>max(1,min(2,lead_ticks)):
        return 'Fresh cooldown moved outside queued attack window'
    return None

def remaining_ticks(data):
    if data.get('tick_scheduler_version')!=1:return None
    tick=data.get('game_tick')
    if type(tick) is not int or tick<0:return 1
    attack=data.get('attack_animation_tick',-1)
    if type(attack) is not int or attack>tick:return 1
    speed=max(2,min(8,math.ceil(data.get('attack_interval_ms',2400)/600)))
    ready=attack+speed if attack>=0 else tick
    override=data.get('normal_attack_ready_tick')
    if type(override) is int:ready=override
    food=data.get('food_attack_ready_tick',data.get('food_ready_tick',0))
    if type(food) is not int:return 1
    return max(0,ready-tick,food-tick)

def food_recovery_tick(data,item):
    tick=data.get('game_tick')
    if data.get('tick_scheduler_version')!=1 or type(tick) is not int:return None
    return tick+(2 if str(item.get('name','')).lower()=='cooked karambwan' else 3)

def normal_ready_tick(data):
    tick=data.get('game_tick',0)
    attack=data.get('attack_animation_tick',-1)
    speed=max(2,min(8,math.ceil(data.get('attack_interval_ms',2400)/600)))
    return data.get('normal_attack_ready_tick',attack+speed if attack>=0 else tick)

def confirmed_food_attack_tick(base,consumed_tick,item):
    delay=2 if str(item.get('name','')).lower()=='cooked karambwan' else 3
    # Add food delay even at the exact ready tick; elapsed recovery can absorb it.
    return max(consumed_tick,base+delay)

def preparation_window(data,minimum):
    remaining=remaining_ticks(data)
    return remaining is not None and remaining>=math.ceil(minimum/0.6)

def display(data):
    attack=remaining_ticks(data)
    if attack is None:return 'Waiting for tick bridge'
    food=max(0,data.get('food_ready_tick',0)-data.get('game_tick',0))
    potion=max(0,data.get('potion_ready_tick',0)-data.get('game_tick',0))
    return f'Attack {attack}t   Food {food}t   Potion {potion}t'

def potion_ready(data,state,now):
    if data.get('tick_scheduler_version')==1:
        return data.get('game_tick',-1)>=state.get('potion_ready_tick',0)
    return now-state.get('last_potion_time',0)>=1.8
