from equipment_space import equipment_fits
import tick_scheduler
from routine_timing import routine_interval
from tick_combat_plan import TickCombatPlan
import los_cover
import combat_recovery
from swap_timing import SwapTiming
from action_budget import ActionBudget
action_budget=ActionBudget()
def emit_swap_timing(event):
    action_budget.observe_swap(event)
    print('[SWAP TIMING] '+json.dumps(event))
    if 'fight_report' in globals():fight_report.record_timing('swap',event)
swap_timing=SwapTiming(emit_swap_timing)
import ground_loot
tick_combat_plan=TickCombatPlan()
LOS_ENABLED=True
from combat_rules import weapon_reach, available_items, usable_weapon
from spell_controls import barrage_point_ready, healing_barrage
from healing_rules import routine_food_deferred, healing_needed, healing_urgent, healing_interrupt_ready
from river_crossing import crossing_candidate, crossing_key, crossing_finished
import microbot_backend as virtual
from session_kills import SessionKills
from controller_lifecycle import ControllerGroupLease,process_alive
controller_lease=None
RUNELITE_PID=None
session_kills=SessionKills()
from gear_cleanup import inventory_room_pair,cleanup_pairs, cleanup_context
from companion_hud import run_status_publisher
from fight_report import FightReport, instrument
from pause_control import PauseControl, clear_interrupted_actions, pause_status_identity
from fog_rules import waypoint_reached, waypoint_short_arrival, fog_needed, fog_step, fog_context_valid, FogRecovery, destination_shifted, damaging_fog
fog_recovery=FogRecovery()
from protection_rules import direct_prayer_context_unchanged,observe_protection_switches, desired_protection, protection_urgent, protection_switch_ready, reserve_attack_preparation
from attack_timing import AttackTiming, record_food_recovery, confirm_food_recovery, clear_food_recovery_after_attack
attack_timing = AttackTiming()

import argparse
import sys
from bridge_contract import InputBlocked, validate_bridge, screen_point
from live_inventory import choose_food, food_changed, FOOD_NAMES
from bridge_reader import read_bridge
from client_api import read_live_state
from potion_rules import choose_potion, dose_changed, dose_total, post_kill_potion, choose_brew
from combat_rules import cycle_weapon, barrage_ready, special_retry_blocked, overlap_counter_weapon, observe_opponent_motion, defer_food_for_attack, special_profile, special_readiness_reason, finishing_opportunity, special_health_ready, committed_weapon, special_ready, defer_food_for_spec, choose_weapon, choose_armour, special_candidate, weapon_style, choose_opening_weapon, special_status, can_attack_from_position, special_commit_valid, maul_followup_ready, special_execution_reason
from movement_rules import movement_plan, move_still_valid, walk_menu_matches, menu_escape_point
from loot_rules import key_count, choose_chest, loot_context_valid
from session_rules import choose_barrier, barrier_context_valid, camera_direction, reset_requeue_after_resume, recovery_camera_direction, entry_still_outside
from offensive_prayers import desired_boosts, missing_boosts, boost_window
import time
import warnings
import ctypes
from ctypes import wintypes
from pathlib import Path
import json
from threading import Thread

VK_ESCAPE = 0x1B  # Inventory Tab / Escape
VK_F5 = 0x74      # Prayer Tab




ROOT = Path(__file__).resolve().parent
fight_report = FightReport(ROOT / "fight_reports")
LIVE_INPUT = False
MOVEMENT_ENABLED = False
CAMERA_ENABLED = True
REQUEUE_ENABLED = True
EXPECTED_PHASE = None
LAST_LOG = {}


def log_limited(key, message, interval=2.0):
    now = time.monotonic()
    if now - LAST_LOG.get(key, -100) >= interval:
        print(message)
        LAST_LOG[key] = now

BRIDGE_PATH = ROOT.parent / "runtime" / "bridge.json"

GEAR_SWITCH_SLOTS = {
    "RANGED": [5, 9],
    "MELEE":  [1, 2],
    "MAGIC":  [6, 10]
}

FOOD_SLOTS = [14, 15, 17, 18, 21, 22, 25, 26, 27]  # Sharks
SPEC_WEAPON_SLOT = 13

PROTECTION_PRAYER_COORDS = {
    "MAGIC":  (605, 332),
    "RANGED": (642, 332),
    "MELEE":  (679, 332),
}

bot_state = {
    "paused": True,
    "tick": 0,
    "last_action": "Waiting...",
    "status_text": "PAUSED (Press F8)",
    "target_found": False,
    "target_name": "None",
    "enemy_style": "NONE",
    "enemy_prayer": "NONE",
    "my_style": "RANGED",
    "combat_live": False,
    "phase": "WAITING",
    "last_action_time": 0.0,
    "engaged_target": "None",
    "active_protection_prayer": "NONE",
    "last_prayer_switch_time": 0.0,
    "last_eat_time": 0.0,
    "last_attack_time": 0.0
}


bot_state["prayer_reaction_variation"]=True
pause_control = PauseControl(bot_state)


def global_listener_thread():
    last_epoch=None
    previous_check=time.monotonic()
    while True:
        started=time.monotonic()
        gap=started-previous_check
        previous_check=started
        try:
            status=virtual.request('status')
            elapsed=time.monotonic()-started
            if gap>0.9 or elapsed>0.4:
                print(f'[HEARTBEAT TIMING] gap_ms={gap*1000:.0f}; request_ms={elapsed*1000:.0f}; armed={status.get("armed")}; wall_ms={time.time()*1000:.0f}',flush=True)
            epoch=pause_status_identity(status)
            bot_state['microbot_global_paused']=status.get('global_paused',False)
            if epoch!=last_epoch:
                last_epoch=epoch
                if not status['armed']:
                    bot_state['paused']=True;pause_control.resume_requested=False
                    bot_state['status_text']='PAUSED (F8 in Microbot)'
                    print(f"[PAUSE STATE] Native pause reason: {status.get('pause_reason','not reported by loaded plugin')}",flush=True)
                elif bot_state['paused']:
                    pause_control.key_event(True,time.monotonic());pause_control.key_event(False,time.monotonic())
        except InputBlocked as exc:
            if not bot_state.get('paused'):print(f'[PAUSE SAFETY] Controller heartbeat unavailable: {exc}; F8 required after connection recovers',flush=True)
            bot_state['paused']=True;pause_control.resume_requested=False
        time.sleep(0.05)


def configure_console_selection():return None


def run_hud_overlay():
    run_status_publisher(bot_state)


def get_runelite_window():
    data=read_target_bridge()
    if data.get('input_backend')!='microbot_virtual':raise InputBlocked('Waiting for Microbot virtual bridge')
    return dict(process_id=data.get('process_id'),canvas_width=data.get('canvas_width'),canvas_height=data.get('canvas_height'))


def bring_runelite_to_front(win_rect):
    # Virtual input does not move or focus any desktop window.
    return


def input_context(win_rect):
    if bot_state["paused"]:
        raise InputBlocked("Paused")
    check_failsafe_corner()
    data = validate_bridge(read_target_bridge())
    if RUNELITE_PID is not None and data.get("process_id")!=RUNELITE_PID:
        raise InputBlocked("Waiting for the RuneLite window that launched this controller")
    swap_timing.observe(data)
    update_session_kills(data)
    if data["phase"] != EXPECTED_PHASE:
        raise InputBlocked("Phase changed during input sequence")
    current = get_runelite_window()
    if current != win_rect:
        raise InputBlocked("RuneLite moved or resized during input sequence")
    bring_runelite_to_front(current)
    if not LIVE_INPUT:
        raise InputBlocked("Diagnostic mode: input disabled; use --live to enable")
    if protection_urgent(data,bot_state,time.monotonic()):
        if ensure_protection_prayer(win_rect,data):
            pending=bot_state.get('direct_protection_pending')
            fresh=validate_bridge(read_target_bridge()) if pending else None
            if (pending and fresh is not None and direct_prayer_context_unchanged(data,fresh)
                    and get_runelite_window()==win_rect):
                data=fresh
                log_limited('prayer-continuation','[PROTECTION CONTINUE] Direct request submitted; fresh attack setup retained',2)
            else:
                raise InputBlocked("Opponent attack style changed: protection prioritized; interrupted action will restart")
    if healing_interrupt_ready(data,bot_state,time.time()):
        if heal_if_needed(win_rect):
            raise InputBlocked("Urgent healing prioritized; interrupted action will restart")
    return data


def press_virtual_key(win_rect,vk_code):
    data=input_context(win_rect)
    virtual.request('key_down',key=vk_code,phase=data['phase'])
    try:time.sleep(0.03)
    finally:virtual.request('release')
    return True


def win32_smooth_move_and_click(win_rect,canvas_x,canvas_y,attack=False,target_name=None,button='left',movement=None,menu_walk=False,input_guard=None,protection=None,expected_weapon_id=None):
    data=input_context(win_rect)
    if input_guard is not None:input_guard(data)
    if movement is not None:validate_movement_input(data,movement,menu_walk)
    if attack:
        if data.get('name')!=target_name:raise InputBlocked('Opponent changed before virtual input')
        canvas_x,canvas_y=data.get('x'),data.get('y')
    screen_point(data,win_rect,canvas_x,canvas_y,attack)
    if button not in ('left','right'):raise InputBlocked('Unsupported virtual mouse button')
    fields=dict(x=int(canvas_x),y=int(canvas_y),button=button,attack=attack,cast=bool(attack and (data.get('ice_barrage_selected') or data.get('blood_barrage_selected'))),target=target_name,phase=data['phase'],protection=protection)
    if expected_weapon_id is not None:fields['expected_weapon_id']=expected_weapon_id
    virtual.request('click',**fields)
    print(f'[VIRTUAL INPUT] {button} canvas=({canvas_x},{canvas_y}); outcome unconfirmed')
    return True


def check_failsafe_corner():
    # F8 in Microbot is the pause control; desktop pointer is independent.
    return


def human_click_canvas(win_rect, canvas_x, canvas_y, allow_queue=False,expected_weapon_id=None,launch_plan=None,queue_lead=1):
    now=time.monotonic()
    if now-bot_state.get("last_attack_launch_at",-100)>=0.6:
        bot_state["attack_launch_until"]=now+0.25
        bot_state["last_attack_launch_at"]=now
    for attempt in range(2):
        try:
            current=input_context(win_rect)
            if launch_plan is not None:
                reason=tick_scheduler.launch_block_reason(current,launch_plan,queue_lead)
                if reason:raise InputBlocked(reason)
            if expected_weapon_id is not None and not any(i.get('id')==expected_weapon_id for i in current.get('equipment',[])):
                raise InputBlocked('Committed weapon not restored after feint; refusing wrong-weapon attack')
            if current.get('loot_priority_active') is True and current.get('combat_engaged') is False:
                raise InputBlocked('Key reserved for crate before next opponent')
            if current.get('weapon_requires_spell') and not (current.get('ice_barrage_selected') or current.get('blood_barrage_selected')):
                raise InputBlocked('Magic weapon requires selected Ice Barrage; refusing staff melee attack')
            if current.get("target_available") is False:
                raise InputBlocked("Opponent is fighting someone else; finding an available opponent")
            if not allow_queue and not attack_timing.due(current,time.time(),bot_state.get('last_eat_time',0)):
                log_limited('attack-already-fired','[ATTACK COOLDOWN] Attack already fired during preparation; continuing on its cooldown',1)
                return False
            if not can_attack_from_position(current,dict(name=current.get("weapon_name",""))):
                raise InputBlocked("Frozen: target out of reach for equipped weapon; selecting a reachable attack")
            def reach_guard(latest):
                if launch_plan is not None:
                    reason=tick_scheduler.launch_block_reason(latest,launch_plan,queue_lead)
                    if reason:raise InputBlocked(reason)
                if latest.get('weapon_requires_spell') and not (latest.get('ice_barrage_selected') or latest.get('blood_barrage_selected')):
                    raise InputBlocked('Ice Barrage selection cleared before attack; refusing staff melee attack')
                if latest.get("target_available") is False:
                    raise InputBlocked("Opponent is fighting someone else; attack cancelled")
                if not can_attack_from_position(latest,dict(name=latest.get("weapon_name",""))):
                    raise InputBlocked("Frozen: target out of reach for equipped weapon; selecting a reachable attack")
            return win32_smooth_move_and_click(win_rect,canvas_x,canvas_y,attack=True,
                                               target_name=bot_state["target_name"],input_guard=reach_guard,expected_weapon_id=expected_weapon_id)
        except InputBlocked as exc:
            if str(exc)!="Opponent moved before mouse-down" or attempt:
                raise
            # No mouse-down occurred. Retry once with newly observed coordinates.



def click_inventory_slot(win_rect, slot_1_indexed):
    if not isinstance(slot_1_indexed, int) or not 1 <= slot_1_indexed <= 28:
        raise InputBlocked("Invalid inventory slot")
    data = input_context(win_rect)
    item=next((item for item in data.get('inventory',[]) if item.get('slot')==slot_1_indexed),None)
    if not data.get('inventory_visible') or item is None:
        raise InputBlocked("Visible inventory slot unavailable")
    return click_control_point(win_rect,item.get('point'))


def click_prayer_coord(win_rect, px, py):
    data = input_context(win_rect)
    if (data["canvas_width"], data["canvas_height"]) != (765, 503) or data.get("resized") is not False:
        raise InputBlocked("Prayer coordinates require Fixed - Classic")
    return win32_smooth_move_and_click(win_rect, px, py)


def ensure_inventory_open(win_rect):
    data = input_context(win_rect)
    require_controls(data)
    if not data.get("inventory_visible") or data.get("widget_selected") or data.get("ice_barrage_selected"):
        open_tab(win_rect, "inventory")
        wait_for_state(win_rect, lambda current: current.get("inventory_visible") is True and not current.get("widget_selected"),
                       "Inventory did not open or spell selection did not clear")


def require_controls(data):
    if data.get("control_version") != 2:
        raise InputBlocked("Rebuild/restart the Java plugin: inventory/spell update required")
    if data.get("menu_open"):
        raise InputBlocked("Close the right-click menu before automated input")


def wait_for_state(win_rect, predicate, message, timeout=1.2):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        current = input_context(win_rect)
        if predicate(current):
            return current
        time.sleep(0.03)
    raise InputBlocked(message)


def click_control_point(win_rect, point):
    if not isinstance(point, dict):
        raise InputBlocked("Visible widget point unavailable; refusing guessed coordinates")
    return win32_smooth_move_and_click(win_rect, point.get("x"), point.get("y"))


def open_tab(win_rect, name):
    data = input_context(win_rect)
    require_controls(data)
    if name not in ('inventory','prayer','magic','combat'):
        raise InputBlocked("Unsupported tab")
    def ready(current):
        return current.get('active_tab')==name and (name!='inventory' or not current.get('widget_selected'))
    if name=='inventory' and data.get('widget_selected'):
        press_virtual_key(win_rect,27)
        data=input_context(win_rect)
    if ready(data):
        return
    key=data.get('tab_hotkeys',{}).get(name)
    if data.get('tab_hotkey_version')==1 and isinstance(key,int) and 112<=key<=123 and key!=119:
        press_virtual_key(win_rect,key)
        try:
            wait_for_state(win_rect,ready,"Tab hotkey not confirmed",timeout=0.3)
            log_limited('tab-hotkey-'+name,f"[TAB KEY] {name}: F{key-111}",5)
            return
        except InputBlocked as exc:
            if str(exc)!="Tab hotkey not confirmed":
                raise
        data=input_context(win_rect)
        require_controls(data)
        if ready(data):return
        log_limited('tab-fallback-'+name,f"[TAB FALLBACK] {name}: key did not open tab; using click",5)
    if data.get('layout_controls_version')==1:
        virtual.request('tab',tab=name,phase=data['phase'])
        wait_for_state(win_rect,ready,"Microbot tab switch not confirmed",timeout=0.8)
        return
    if data.get("resized") is not False:
        raise InputBlocked("Tab click fallback requires Fixed - Classic")
    click_control_point(win_rect, data.get("tabs", {}).get(name))
    if data.get('tab_hotkey_version')==1:
        wait_for_state(win_rect,ready,"Tab did not open after fallback click",timeout=0.6)
    else:
        time.sleep(0.08)


def prepare_magic_attack(win_rect):
    data = input_context(win_rect)
    require_controls(data)
    if not data.get("weapon_requires_spell"):
        return
    if not barrage_ready(data):
        raise InputBlocked('Magic below 94; restoring or selecting another attack instead of Ice Barrage')
    spell=healing_barrage(data,opener=bot_state.get('opener_pending',False) or data.get('phase')=='COUNTDOWN')
    # Retain a selected supported cast through its launch instead of thrashing tabs.
    if data.get('ice_barrage_selected') or data.get('blood_barrage_selected'):
        return
    label='Blood Barrage' if spell=='blood_barrage' else 'Ice Barrage'
    try:
        print(f"[SPELL] Weapon={data.get('weapon_name')}; selecting {label}")
        open_tab(win_rect, "magic")
        if spell=='blood_barrage' and not barrage_point_ready(input_context(win_rect),spell):
            spell='ice_barrage';label='Ice Barrage'
        data=wait_for_state(win_rect,lambda current:barrage_point_ready(current,spell),
                           f"{label} widget unavailable; check spellbook and spell filters")
        point=data[spell]
        def spell_guard(latest):
            if not barrage_point_ready(latest,spell) or latest.get(spell)!=point:
                raise InputBlocked(f'{label} widget unavailable after spellbook changed')
        win32_smooth_move_and_click(win_rect,point['x'],point['y'],input_guard=spell_guard)
        wait_for_state(win_rect,lambda current:current.get(spell+'_selected') is True,
                       f"{label} selection was not confirmed; check runes and Magic level")
    except InputBlocked:
        bot_state['magic_retry_after']=time.monotonic()+3
        raise
    bot_state.pop('magic_retry_after',None)



def observe_pending_food(data):
    pending=bot_state.get('pending_food')
    if not pending:return None
    if data.get('phase') in ('REQUEUE','WAITING') or data.get('my_hp',1)<=0:
        bot_state.pop('pending_food',None);return 'cancelled'
    if data.get('timestamp_ms',0)<pending['submitted']*1000:return None
    if food_changed(data.get('inventory',[]),pending['item']):
        confirm_food_recovery(data,bot_state,pending['item'],pending['submitted'])
        bot_state['last_food_confirmed_mono']=time.monotonic()
        bot_state['routine_food_attack_window']=dict(target=pending.get('target'),baseline=pending.get('attack_baseline',0),confirmed=bot_state['last_food_confirmed_mono'])
        bot_state.pop('pending_food',None)
        if fight_report.active: fight_report.counts['Food consumed']+=1
        print(f"[EAT OBSERVED] Food changed in slot {pending['item']['slot']}; background confirmation")
        return 'observed'
    if time.time()>=pending['deadline']:
        bot_state.pop('pending_food',None)
        print('[EAT UNCONFIRMED] No consumption evidence; food click will not be counted')
        return 'expired'
    return None


def eat_food(win_rect):
    if bot_state.get('pending_food'):return False
    initial = input_context(win_rect)
    require_controls(initial)
    if choose_food(initial.get("inventory", [])) is None:
        log_limited("no-food", "[FOOD EMPTY] No supported food; continuing other combat actions", 5)
        return False
    ensure_inventory_open(win_rect)
    data = input_context(win_rect)
    require_controls(data)
    if not healing_needed(data):return False
    selected = choose_food(data.get("inventory", []))
    if selected is None:
        log_limited("no-food", "[FOOD EMPTY] Food no longer available; continuing other combat actions", 5)
        return False
    if not isinstance(selected.get("point"), dict):
        raise InputBlocked("Food widget position unavailable; refusing guessed slot coordinates")
    print(f"[EAT] HP={data.get('my_hp')}; {selected['name']} in actual slot {selected['slot']}")
    click_control_point(win_rect, selected["point"])
    bot_state["last_eat_time"] = time.time()
    record_food_recovery(data,bot_state,selected,bot_state['last_eat_time'])
    bot_state["last_heal_time"] = time.time()
    bot_state["spec_interrupted_by_heal"] = True
    bot_state["last_action"] = f"Food click submitted: slot {selected['slot']}"
    bot_state['pending_food']=dict(item=dict(selected),submitted=bot_state['last_eat_time'],deadline=time.time()+1.3,target=data.get('name'),attack_baseline=data.get('attack_animation_ms',0))
    if data.get('phase')=='COMBAT':
        bot_state['post_food_attack']=dict(target=data.get('name'),started=time.monotonic(),
                                         baseline=data.get('attack_animation_ms',0))
    return True


def heal_if_needed(win_rect):
    if bot_state.get('pending_food'):return False
    previous=bot_state.get('handling_healing',False)
    bot_state['handling_healing']=True
    try:
        data=input_context(win_rect)
        if not healing_needed(data):return False
        if not healing_urgent(data) and (defer_food_for_attack(data,attack_timing.pending,time.time()) or routine_food_deferred(data,bot_state,time.monotonic())):
            return False
        if (data.get('direct_protection_version')==1 and desired_protection(data)=='MELEE'
                and data.get('my_prayer')!='MELEE'):
            ensure_protection_prayer(win_rect,data)
        if choose_food(data.get("inventory",[])) is not None:
            return eat_food(win_rect)
        if handle_brew_recovery(win_rect,data):return True
        return handle_brew(win_rect,data)
    finally:
        bot_state['handling_healing']=previous


def record_potion_submission(data,item,kind):
    now=time.time()
    bot_state['last_potion_time']=now
    if data.get('tick_scheduler_version')==1:bot_state['potion_ready_tick']=data['game_tick']+3
    bot_state['pending_potion']=dict(item=dict(item),kind=kind,
                                    doses=dose_total(data.get('inventory',[]),item['name']),deadline=now+1.5)


def observe_pending_potion(data):
    pending=bot_state.get('pending_potion')
    if not pending:return None
    if data.get('phase') in ('REQUEUE','WAITING') or data.get('my_hp',1)<=0:
        bot_state.pop('pending_potion',None);return 'cancelled'
    total=dose_total(data.get('inventory',[]),pending['item']['name'])
    if total is not None and pending['doses'] is not None and total<pending['doses']:
        bot_state.pop('pending_potion',None)
        if data.get('tick_scheduler_version')==1:
            bot_state['potion_ready_tick']=max(bot_state.get('potion_ready_tick',0),data['game_tick']+3)
        if fight_report.active:
            fight_report.counts['Brew doses' if pending['kind']=='brew' else 'Potion doses']+=1
        print(f"[POTION OBSERVED] {pending['item']['name']}; total doses decreased; background confirmation")
        return 'observed'
    if time.time()>=pending['deadline']:
        bot_state.pop('pending_potion',None)
        print('[POTION UNCONFIRMED] No dose decrease; not counted')
        return 'expired'
    return None


def handle_brew(win_rect,data):
    if bot_state.get('pending_potion'):return False
    item=choose_brew(data)
    if item is None:
        return False
    if not tick_scheduler.potion_ready(data,bot_state,time.time()):
        return False
    ensure_inventory_open(win_rect)
    current=input_context(win_rect)
    item=choose_brew(current)
    if item is None:
        return False
    point=item.get("point")
    if not isinstance(point,dict):
        raise InputBlocked("Brew widget unavailable; refusing guessed coordinates")
    def guard(latest):
        candidate=choose_brew(latest)
        if (candidate is None or candidate.get("id")!=item.get("id") or candidate.get("slot")!=item.get("slot")
                or candidate.get("point")!=point):
            raise InputBlocked("Brew healing context changed before click")
    print(f"[BREW] HP={current.get('my_hp')}; {item['name']} from observed slot {item['slot']}")
    win32_smooth_move_and_click(win_rect,point["x"],point["y"],input_guard=guard)
    record_potion_submission(current,item,'brew')
    bot_state["last_heal_time"]=time.time()
    bot_state['last_brew_time']=time.monotonic()
    bot_state['brew_recovery_pending']=True
    bot_state["spec_interrupted_by_heal"]=True
    bot_state["last_action"]="Drinking fallback healing brew"
    return True


def handle_brew_recovery(win_rect,data):
    if data.get('phase') not in ('COMBAT','SEARCHING','LOOTING','NAVIGATING'):return False
    if bot_state.get('pending_potion'):return False
    recovering=bot_state.get('brew_recovery_pending',False)
    plan=choose_potion(data,recovering=recovering)
    if plan is None:
        if recovering and data.get('my_hp',99)>45:bot_state.pop('brew_recovery_pending',None)
        return False
    if not recovering and not plan['reason'].startswith('Restore drained '):return False
    if healing_urgent(data) and (choose_food(data.get('inventory',[])) is not None or choose_brew(data) is not None):return False
    if not tick_scheduler.potion_ready(data,bot_state,time.time()):
        log_limited('brew-recovery-wait','[BREW RECOVERY] Restore/reboost needed; waiting for potion cooldown while combat continues',2)
        return False
    remaining=tick_scheduler.remaining_ticks(data)
    current_weapon=next((i for i in available_items(data) if i.get('equipped') and i.get('equip_slot')==3),dict(name=data.get('weapon_name','')))
    if (data.get('phase')=='COMBAT' and data.get('valid') is True
            and (attack_timing.pending or bot_state.get('pending_spec')
                 or (remaining is not None and remaining<=1 and usable_weapon(data,current_weapon)))):
        return False  # Launch/confirm the attack first; drink during its recovery.
    print(f"[BREW RECOVERY] {plan['reason']}")
    return handle_potions(win_rect,data,recovering=recovering)


def magic_restore_needed(data):
    if barrage_ready(data):return False
    current=dict(name=data.get('weapon_name',''))
    if weapon_style(current)=='MAGIC':return True
    return (data.get('self_freeze_ticks',0)>0 and not can_attack_from_position(data,current)
            and any(weapon_style(i)=='MAGIC' and can_attack_from_position(data,i) for i in available_items(data)))


def handle_smart_combat_overrides(win_rect, bridge_data):
    if bridge_data.get("phase") not in ("COMBAT","SEARCHING"):
        return False

    my_hp = bridge_data.get("my_hp", 99)
    enemy_style = bridge_data.get("enemy_style", "NONE")
    now = time.time()

    finish_candidate=special_candidate(bridge_data) if finishing_opportunity(bridge_data) else None
    finishing_ready=(finish_candidate is not None and finish_candidate.get('approach_steps',0)<=1
                     and special_ready(bridge_data,bot_state,now,time.monotonic()))
    # Emergency healing stays first; an executable finisher can precede routine food.
    if (healing_needed(bridge_data) and (now - bot_state["last_eat_time"] >= 1.8)
            and (healing_urgent(bridge_data) or (not finishing_ready and not defer_food_for_spec(bridge_data,bot_state,time.monotonic())
                                  and not defer_food_for_attack(bridge_data,attack_timing.pending,now)))):
        if heal_if_needed(win_rect):
            return True

    # A ready finisher follows emergency healing and precedes prayer/tab work.
    if finishing_ready and attempt_special(win_rect,bridge_data):
        return True

    if ensure_protection_prayer(win_rect,bridge_data):
        return False  # Continue normal attack handling after a protection change.

    if bridge_data.get("post_kill_loot_window") is True and bridge_data.get("combat_engaged") is False:
        return handle_potions(win_rect,bridge_data,post_kill=True)
    if magic_restore_needed(bridge_data):
        # Restoring an unusable spell is corrective preparation, not an optional
        # boost. Otherwise the pending-attack guard can perpetuate failed casts.
        return handle_potions(win_rect,bridge_data)
    if attack_timing.pending or bot_state.get('pending_spec') or bot_state.get('attack_retry'):
        return False  # Optional potions must not interrupt an attack awaiting confirmation.
    if bridge_data.get('phase')=='COMBAT':
        if attempt_special(win_rect,bridge_data,preparing=True):return True
        if not boost_window(bridge_data,now,minimum=1.4):
            return False  # Do not spend a ready attack turn topping boosts back up.
        if prepare_next_weapon(win_rect,bridge_data):return True
    return handle_potions(win_rect, bridge_data)


def ensure_protection_prayer(win_rect, data, initial=None):
    previous=bot_state.get("handling_protection",False)
    bot_state["handling_protection"]=True
    try:
        desired=initial if data.get('phase')=='COUNTDOWN' and initial in ('MELEE','RANGED','MAGIC') else desired_protection(data)
        current=data.get("my_prayer","NONE")
        if desired not in ("MELEE","RANGED","MAGIC"):
            return False
        if desired==current:
            acknowledged=bot_state.get('direct_protection_pending')
            if acknowledged and acknowledged.get('target')==data.get('name') and acknowledged.get('desired')==current:
                bot_state['direct_protection_failures']=0
                bot_state.pop('direct_protection_retry_after',None)
            bot_state.pop("protection_candidate",None)
            bot_state.pop('direct_protection_pending',None)
            return False
        pending=bot_state.get('direct_protection_pending')
        if pending:
            if pending['target']==data.get('name') and pending['desired']==desired:
                if time.monotonic()<pending['deadline']:return False
                failures=bot_state.get('direct_protection_failures',0)+1
                bot_state['direct_protection_failures']=failures
                bot_state['direct_protection_disabled']=failures>=3
                bot_state['direct_protection_retry_after']=time.monotonic()+3
                print('[PROTECTION FALLBACK] Direct activation unconfirmed; verified widget now, bounded direct retry later')
            bot_state.pop('direct_protection_pending',None)
        if data.get("protection_version")!=4:
            log_limited("protection-version","[PROTECTION SKIPPED] Restart runClient for verified protection controls",5)
            return False
        if not protection_switch_ready(data,bot_state,time.monotonic()):
            return False
        if time.monotonic()<bot_state.get("protection_widget_retry_after",0):
            return False
        if time.monotonic()-bot_state.get("last_protection_attempt",-100)<(0.15 if desired=='MELEE' else 0.3):
            return False
        bot_state["last_protection_attempt"]=time.monotonic()
        target=data.get("name")
        if data.get('phase')=='COMBAT' and data.get('direct_protection_version')==1 and not bot_state.get('direct_protection_disabled') and time.monotonic()>=bot_state.get('direct_protection_retry_after',0):
            virtual.request('protection',protection=desired,target=target,phase=data['phase'])
            bot_state['direct_protection_pending']=dict(target=target,desired=desired,deadline=time.monotonic()+(0.65 if desired=='MELEE' else 1.0))
            bot_state['last_action']=f'Protection submitted: {desired}'
            print(f'[PROTECTION SUBMITTED] {current} -> {desired}; direct action, activation unconfirmed')
            return True
        open_tab(win_rect,"prayer")
        data=input_context(win_rect)
        if data.get("name")!=target or (initial is None and desired_protection(data)!=desired):
            return False
        icon=desired
        entry=data.get("protection_prayers",{}).get(icon,{})
        if entry.get("active") is True:
            return False
        point=entry.get("point")
        if not isinstance(point,dict):
            bot_state["protection_widget_retry_after"]=time.monotonic()+2
            log_limited("protection-widget","[PROTECTION SKIPPED] Protection icon unavailable; retry held for 2 seconds",2)
            return False
        if data.get("my_prayer")==desired:
            return False
        def guard(latest):
            if (latest.get("name")!=target or (initial is None and desired_protection(latest)!=desired)
                    or latest.get("my_prayer")==desired
                    or latest.get("protection_prayers",{}).get(icon,{}).get("active") is True
                    or latest.get("protection_prayers",{}).get(icon,{}).get("point")!=point):
                raise InputBlocked("Protection context changed before click")
        win32_smooth_move_and_click(win_rect,point["x"],point["y"],input_guard=guard,protection=icon)
        try:
            latest=wait_for_state(win_rect,lambda state:state.get("my_prayer")==desired,
                                  "Protection prayer activation unconfirmed",timeout=0.45)
        except InputBlocked as exc:
            log_limited("protection-unconfirmed",f"[PROTECTION UNCONFIRMED] {exc}",1)
            return True
        bot_state["active_protection_prayer"]=desired
        bot_state["last_action"]=f"Protection observed: {desired}"
        print(f"[PROTECTION OBSERVED] {current} -> {desired}; enemy={latest.get('enemy_weapon_name','unknown')}; distance={latest.get('enemy_distance','?')}; staff_melee_animation={latest.get('enemy_staff_melee_animation',-1)}")
        return True
    finally:
        bot_state["handling_protection"]=previous

def submit_equipment_item(win_rect,item,data,reason='loadout'):
    if data.get('equipment_action_version')==1:
        result=virtual.request('equip',item_id=item['id'],phase=data['phase'],target=data.get('name','None'))
    else:result=click_control_point(win_rect,item.get('point'))
    swap_timing.submitted(data,item,reason)
    return result


def equip_observed_item(win_rect, item,input_guard=None):
    data = input_context(win_rect)
    if input_guard is not None:input_guard(data)
    if any(entry.get("id") == item["id"] for entry in data.get("equipment", [])):
        return
    if not equipment_fits(data,item):
        raise InputBlocked('Inventory full for this equipment switch; keeping current loadout')
    ensure_inventory_open(win_rect)
    data = input_context(win_rect)
    if input_guard is not None:input_guard(data)
    current = next((entry for entry in data.get("inventory", []) if entry.get("id") == item["id"]), None)
    if current is None:
        raise InputBlocked(f"Equipment no longer in inventory: {item['name']}")
    if not equipment_fits(data,current):
        raise InputBlocked('Inventory full for this equipment switch; keeping current loadout')
    print(f"[GEAR] Equipping {current['name']} from slot {current['slot']}")
    submit_equipment_item(win_rect,current,data)
    wait_for_state(win_rect, lambda bridge: any(entry.get("id") == item["id"] for entry in bridge.get("equipment", [])),
                   f"Equipment change unconfirmed: {item['name']}", timeout=0.85)
    bot_state["last_action"] = f"Equipped: {item['name']}"


def check_same_opponent(data, target):
    if data.get("name") != target or data.get("valid") is not True:
        raise InputBlocked("Opponent changed or left the viewport during gear sequence")


def ensure_offensive_prayers(win_rect, style):
    if time.monotonic()<bot_state.get('offense_retry_after',0):return False
    data = input_context(win_rect)
    if data.get("phase")=="COMBAT" and not boost_window(data,time.time()):
        return False  # Never make a ready attack wait for offensive prayer setup.
    if data.get("phase")=="COMBAT":
        now=time.monotonic()
        if now-bot_state.get("last_any_boost_attempt",-100)<6:
            return False
        key=(data.get("name"),style)
        if bot_state.get("boost_candidate")!=key:
            bot_state["boost_candidate"]=key
            bot_state["boost_candidate_since"]=now
            return False
        if now-bot_state.get("boost_candidate_since",now)<0.35:
            return False
    acknowledgement_timeout=0.2 if data.get("phase")=="COMBAT" else 0.85
    if data.get("offense_version") != 2:
        log_limited("boost-version","[BOOST SKIPPED] Restart runClient for offensive prayer widgets",5)
        return False
    desired = desired_boosts(data,style)
    if not missing_boosts(data,style):
        return True
    if bot_state.get("last_boost_style")==style and time.monotonic()-bot_state.get("last_boost_attempt",-100)<2:
        return False
    bot_state["last_boost_style"] = style
    bot_state["last_boost_attempt"] = time.monotonic()
    if data.get("phase")=="COMBAT":
        bot_state["last_any_boost_attempt"]=time.monotonic()
    open_tab(win_rect,"prayer")
    try:
        data = wait_for_state(win_rect,lambda bridge:all(bridge.get("offensive_prayers",{}).get(name,{}).get("active") is True
                              or isinstance(bridge.get("offensive_prayers",{}).get(name,{}).get("point"),dict) for name in desired),
                              "Offensive prayer widgets unavailable; check prayer filters",timeout=acknowledgement_timeout)
        for name in desired:
            data = input_context(win_rect)
            entry = data.get("offensive_prayers",{}).get(name,{})
            if entry.get("active") is True:
                continue
            point = entry.get("point")
            if not isinstance(point,dict):
                raise InputBlocked("Offensive prayer widgets unavailable; check prayer filters")
            def guard(current, prayer=name, expected=point):
                state = current.get("offensive_prayers",{}).get(prayer,{})
                if current.get("phase")=="COMBAT" and not boost_window(current,time.time(),minimum=0.4):
                    raise InputBlocked("Offensive prayer deferred; next attack approaching")
                if state.get("active") is True or state.get("point")!=expected:
                    raise InputBlocked("Offensive prayer changed before click")
            win32_smooth_move_and_click(win_rect,point["x"],point["y"],input_guard=guard)
        wait_for_state(win_rect,lambda bridge:all(bridge.get("offensive_prayers",{}).get(name,{}).get("active") is True for name in desired),
                       "Offensive prayer activation unconfirmed",timeout=acknowledgement_timeout)
        print(f"[BOOST OBSERVED] {style}: {', '.join(desired)}")
        return True
    except InputBlocked as exc:
        if not str(exc).startswith("Offensive prayer"):
            raise
        log_limited("boost-unconfirmed",f"[BOOST SKIPPED] {exc}; continuing combat",2)
        bot_state['offense_retry_after']=time.monotonic()+5
        return False


def equip_loadout(win_rect, weapon, style, target=None, essential_only=False):
    data = input_context(win_rect)
    if not equipment_fits(data,weapon):
        log_limited('equip-space','[GEAR DEFERRED] No free slot for weapon/shield displacement; using current loadout',3)
        return False
    armour=choose_armour(data,style,weapon)
    if essential_only:armour=[item for item in armour if item.get('equip_slot')==13]
    requested = armour+[weapon]
    requested = list({item["id"]:item for item in requested}.values())
    equipped={item.get("id") for item in data.get("equipment",[])}
    essential_ids={weapon['id']}|{item['id'] for item in armour if item.get('equip_slot')==13}
    if essential_only and essential_ids.issubset(equipped):
        bot_state['my_style']=style
        return True  # Let already-usable attacks go; armour catches up during cooldown.
    if all(item["id"] in equipped for item in requested):
        bot_state["my_style"]=style
        return True
    ensure_inventory_open(win_rect)
    clicked = []
    for item in requested:
        current = input_context(win_rect)
        if target is not None:
            check_same_opponent(current,target)
            if (healing_needed(current) and choose_food(current.get("inventory",[])) is not None
                    and time.time()-bot_state.get("last_eat_time",0)>2.2):
                return False
        if any(entry.get("id")==item["id"] for entry in current.get("equipment",[])):
            continue
        found = next((entry for entry in current.get("inventory",[]) if entry.get("id")==item["id"]),None)
        if found is None or current.get("widget_selected"):
            raise InputBlocked(f"Gear item unavailable or spell still selected: {item['name']}")
        if not equipment_fits(current,found):
            log_limited('equip-space','[GEAR DEFERRED] Inventory changed; blocked switch skipped',3)
            return False
        print(f"[GEAR BATCH] {found['name']} from observed slot {found['slot']}")
        submit_equipment_item(win_rect,found,current)
        clicked.append(item["id"])
    if clicked:
        wanted = essential_ids if essential_only else {item["id"] for item in requested}
        try:
            data = wait_for_state(win_rect,lambda bridge: wanted.issubset({entry.get("id") for entry in bridge.get("equipment",[])}),
                                  "Gear batch not fully observed",timeout=0.85)
        except InputBlocked:
            data = input_context(win_rect)
            if essential_only and not essential_ids.issubset({entry.get('id') for entry in data.get('equipment',[])}):
                log_limited('gear-essential-wait','[GEAR WAIT] Weapon or compatible ammunition not yet observed',0.5)
                return False
            if not any(entry.get("id")==weapon["id"] for entry in data.get("equipment",[])):
                log_limited("gear-wait",f"[GEAR WAIT] Weapon not yet observed: {weapon['name']}",0.5)
                return False
            print("[GEAR PARTIAL] Weapon observed; armour will reconcile on a later cycle")
    bot_state["my_style"] = style
    return any(entry.get("id")==weapon["id"] for entry in data.get("equipment",[]))


def cancel_owned_special(win_rect):
    if not bot_state.get("spec_armed_by_bot"):
        bot_state["pending_spec"] = None
        return
    data = input_context(win_rect)
    if data.get("spec_enabled"):
        if data.get('native_spec_state_version')==1 and data.get('native_spec_orb_ready') is True:
            virtual.request('spec_state',enabled=False,minimum_energy=0,phase=data['phase'])
            print('[NATIVE SPEC] Disable requested through special orb')
        else:
            open_tab(win_rect,"combat")
            data = wait_for_state(win_rect,lambda bridge:isinstance(bridge.get("spec_button"),dict),"Special button unavailable")
            click_control_point(win_rect,data["spec_button"])
        wait_for_state(win_rect,lambda bridge:bridge.get("spec_enabled") is False,"Could not confirm special cancellation",timeout=0.85)
    bot_state["spec_armed_by_bot"] = False
    bot_state["pending_spec"] = None


def resume_special_after_food(win_rect,data,pending,weapon):
    if (not pending.get('prepared_early') or pending.get('healing_requeued')
            or not bot_state.get('spec_interrupted_by_heal') or healing_urgent(data)
            or not special_commit_valid(data,weapon,pending['target'],committed=True)):
        return False
    now=time.monotonic()
    until=pending.setdefault('healing_resume_until',min(now+1.5,pending['submitted_mono']+5))
    if now>=until:return False
    if bot_state.get('pending_food'):
        return True  # Keep the plan while consumption is confirmed in the background.
    if bot_state.get('last_food_confirmed_mono',-1)<pending['submitted_mono']:return False
    if not data.get('spec_enabled') or data.get('tick_scheduler_version')!=1:return False
    # One requeue after confirmed food; do not repeatedly restart a failing special.
    if not human_click_canvas(win_rect,data.get('x'),data.get('y'),allow_queue=True):return False
    pending['healing_requeued']=True
    pending['deadline']=min(pending['submitted_mono']+6,now+(tick_scheduler.remaining_ticks(data) or 0)*0.6+0.9)
    bot_state['spec_interrupted_by_heal']=False
    print('[SPEC REQUEUED] Kept special weapon after food; target requeued on updated recovery ticks')
    return True


def process_pending_spec(win_rect):
    pending = bot_state.get("pending_spec")
    data = input_context(win_rect)
    if not pending:
        if bot_state.get("spec_armed_by_bot"):
            cancel_owned_special(win_rect)
        return False
    if data.get("spec_energy",0)<pending["energy"]:
        bot_state.pop('attack_cycle_weapon',None)
        print("[SPEC OBSERVED] Special energy decreased; damage is unconfirmed")
        bot_state["pending_spec"] = None
        bot_state["spec_armed_by_bot"] = data.get('spec_enabled') is True
        bot_state["spec_failure_streak"]=0
        if pending.get("instant"):
            restore_after_maul(win_rect,data,pending)
        else:
            restore_after_normal_special(win_rect,data,pending)
        return False
    expected = pending.get("weapon_id")
    weapon=next((item for item in data.get("equipment",[]) if item.get("id")==expected),{})
    if resume_special_after_food(win_rect,data,pending,weapon):return True
    eligible=special_commit_valid(data,weapon,pending["target"],committed=pending.get('prepared_early',False))
    tick=data.get('game_tick')
    ready=pending.get('ready_tick')
    if not pending.get('instant') and type(tick) is int and type(ready) is int:
        # Confirm energy first. Food may legitimately move the usable attack tick.
        ready=max(ready,data.get('food_attack_ready_tick',0))
        pending['ready_tick']=ready
        if (eligible and tick>=ready+1 and tick<ready+2 and not pending.get('target_requeued')
                and not bot_state.get('spec_interrupted_by_heal') and data.get('spec_enabled') is True
                and data.get('interacting_name')!=pending['target']):
            if human_click_canvas(win_rect,data.get('x'),data.get('y'),allow_queue=True):
                pending['target_requeued']=True
                print('[SPEC RETRY] Lost target interaction; one requeue after usable attack tick')
        if tick>=ready+2:pending['deadline']=min(pending['deadline'],time.monotonic())
    if eligible and not bot_state.get("spec_interrupted_by_heal") and time.monotonic()<pending["deadline"]:
        log_limited("spec-wait","[SPEC WAITING] Submitted attack awaiting its usable attack tick",0.6)
        return True
    reason="healing interrupted special; returning to normal attacks" if bot_state.get("spec_interrupted_by_heal") else (special_execution_reason(data,weapon,pending["target"],committed=pending.get('prepared_early',False)) or "no energy decrease before deadline")
    print(f"[SPEC CANCELLED] {reason}; distance={data.get('enemy_distance')}; frozen={data.get('self_freeze_ticks')}; energy={pending.get('energy')}->{data.get('spec_energy')}")
    cancel_owned_special(win_rect)
    if pending.get("instant"):
        restore_after_maul(win_rect,data,pending)
    else:
        restore_after_normal_special(win_rect,data,pending,completed=False)
    bot_state["spec_failure_streak"]=bot_state.get("spec_failure_streak",0)+1
    bot_state["next_spec_after"] = time.monotonic()+(0.3 if bot_state.get("spec_interrupted_by_heal") else 8)
    bot_state["last_attack_time"] = 0
    return False


def restore_after_normal_special(win_rect,data,pending,completed=True):
    if data.get('phase')!='COMBAT' or data.get('name')!=pending.get('target'):return False
    weapon=choose_weapon(data,allow_magic=magic_preparation_allowed(data))
    if weapon is None or weapon.get('id')==pending.get('weapon_id'):return False
    bot_state['aborted_spec_return']=dict(target=pending['target'],special_id=pending['weapon_id'],weapon_id=weapon['id'],reason='completed' if completed else 'aborted')
    # Keep this request if healing/manual input temporarily prevents restoration.
    return recover_aborted_special(win_rect,data)


def restore_after_maul(win_rect,data,pending):
    if type(pending.get('normal_resume_tick')) is int:
        bot_state['normal_attack_ready_tick']=pending['normal_resume_tick']
    bot_state["resume_normal_after"]=pending.get("normal_resume_after",time.monotonic())
    previous=next((item for item in data.get("inventory",[]) if item.get("id")==pending.get("return_weapon_id")),None)
    if previous is not None:
        equip_observed_item(win_rect,previous)
        bot_state["my_style"]=weapon_style(previous) or bot_state.get("my_style")


def recover_aborted_special(win_rect,data):
    recovery=bot_state.get('aborted_spec_return')
    if not recovery or bot_state.get('pending_spec'):return False
    if data.get('phase')!='COMBAT' or data.get('name')!=recovery['target']:
        bot_state.pop('aborted_spec_return',None);return False
    if healing_urgent(data):return False  # Emergency/spec-threat healing first.
    if not any(i.get('id')==recovery['special_id'] for i in data.get('equipment',[])):
        bot_state.pop('aborted_spec_return',None);return False
    previous=next((i for i in data.get('inventory',[]) if i.get('id')==recovery['weapon_id']),None)
    if previous is None:
        bot_state.pop('aborted_spec_return',None);return False
    reserve_attack_preparation(bot_state,time.monotonic())
    if bot_state.get('spec_armed_by_bot'):
        cancel_owned_special(win_rect)
    equip_observed_item(win_rect,previous)
    bot_state['my_style']=weapon_style(previous) or bot_state.get('my_style')
    bot_state.pop('aborted_spec_return',None)
    completed=recovery.get('reason')=='completed'
    bot_state['last_action']='Normal weapon restored after special' if completed else 'Returned to normal weapon after special opportunity closed'
    print('[SPEC RETURN] Normal weapon restored after observed special' if completed else '[SPEC RECOVERY] Restored normal weapon after aborted special preparation')
    return True


def attempt_special(win_rect, data, instant_only=False,preparing=False):
    if preparing and (instant_only or data.get('tick_scheduler_version')!=1
                      or bot_state.get('opener_pending') or attack_timing.pending):return False
    ready_reason=special_readiness_reason(data,bot_state,time.time(),time.monotonic(),instant=instant_only,preparing=preparing)
    if ready_reason:
        weapons=[item for item in data.get('equipment',[])+data.get('inventory',[])
                 if special_profile(item) and (not instant_only or special_profile(item).get('instant'))]
        if weapons:
            log_limited('spec-readiness',f"[SPEC HELD] {ready_reason}; HP={data.get('my_hp')}; distance={data.get('enemy_distance')}; frozen={data.get('self_freeze_ticks')}; energy={data.get('spec_energy')}",4)
        return False
    candidate = special_candidate(data,instant_only=True) if instant_only else special_candidate(data)
    if candidate is None:
        reason=special_status(data)
        if reason:
            log_limited("special-held",f"[SPEC HELD] {reason}",4)
        return False
    if preparing and candidate.get('special_instant'):return False
    if special_retry_blocked(data,bot_state,time.monotonic()):
        return False
    if candidate.get("special_style","MELEE")=="MELEE":
        distance=data.get("enemy_distance",99)
        if distance>2 or (distance==2 and data.get("self_freeze_ticks",0)>0):return False
        if distance==0 and data.get("self_freeze_ticks",0)>0:return False
    reserve_attack_preparation(bot_state,time.monotonic())
    bot_state["spec_interrupted_by_heal"]=False
    if finishing_opportunity(data):
        print(f"[FINISHING SPEC] Enemy estimated below 30 HP; {candidate['name']}; distance={data.get('enemy_distance')}; energy={data.get('spec_energy')}%")
    target = data.get("name")
    if candidate.get("special_instant"):
        if data.get('tick_scheduler_version')==1:
            candidate=dict(candidate,normal_resume_tick=data.get('game_tick',0)+(tick_scheduler.remaining_ticks(data) or 0))
        baseline=data.get('attack_animation_ms',0)
        observed=max(data.get('timestamp_ms',0),data.get('control_observed_ms',0))
        already_held=any(i.get('id')==candidate['id'] for i in data.get('equipment',[]))
        if not already_held and observed-baseline>1200:
            log_limited('maul-late','[MAUL DEFERRED] Too late to switch and spec in this follow-up window; continuing normal attacks',2)
            return False
        if (bot_state.get('last_maul_setup_target')==target
                and baseline<=bot_state.get('last_maul_setup_attack_ms',0)):
            return False
        bot_state['last_maul_setup_target']=target
        bot_state['last_maul_setup_attack_ms']=baseline
        candidate=dict(candidate,return_weapon_id=next((item.get("id") for item in data.get("equipment",[]) if item.get("equip_slot")==3 and item.get("id")!=candidate["id"]),None),
                       normal_resume_after=time.monotonic()+max(0,data.get("attack_interval_ms",2400)/1000-(time.time()-data.get("attack_animation_ms",0)/1000)))
    if not candidate.get('special_instant'):
        candidate=dict(candidate,return_weapon_id=next((i.get('id') for i in data.get('equipment',[])
                       if i.get('equip_slot')==3 and i.get('id')!=candidate['id']),None))
    bot_state.pop('attack_cycle_weapon',None)
    bot_state["last_spec_attempt"] = time.monotonic()
    bot_state["next_spec_after"] = time.monotonic()+0.6  # A preparation failure must not consume a full spec retry interval.
    # A short special opportunity should not wait for an entire armour batch.
    # Ammunition is essential for ranged specials, unlike optional armour upgrades.
    if candidate.get("special_style")=="RANGED":
        for item in choose_armour(data,"RANGED",candidate):
            if item.get("equip_slot")==13:
                equip_observed_item(win_rect,item)
    if candidate.get('return_weapon_id') is not None:
        bot_state['aborted_spec_return']=dict(target=target,special_id=candidate['id'],weapon_id=candidate['return_weapon_id'])
    def setup_guard(latest):
        reason=special_execution_reason(latest,candidate,target,committed=preparing,require_equipped=False)
        if reason:
            bot_state['next_spec_after']=time.monotonic()+1.2
            raise InputBlocked(f'Special setup changed before equip: {reason}')
    equip_observed_item(win_rect,candidate,input_guard=setup_guard)
    current = input_context(win_rect)
    reason=special_execution_reason(current,candidate,target,committed=preparing)
    if reason:
        print(f"[SPEC SKIPPED] After equip: {reason}; restoring normal attack")
        if reason in ('frozen outside weapon reach','target left special range'):
            bot_state['next_spec_after']=time.monotonic()+1.2
        recover_aborted_special(win_rect,current)
        return False
    bot_state["my_style"]=candidate.get("special_style","MELEE")
    native_spec=(not candidate.get('special_instant') and current.get('native_spec_state_version')==1
                 and current.get('native_spec_orb_ready') is True)
    if not native_spec:
        open_tab(win_rect,"combat")
        current = wait_for_state(win_rect,lambda bridge:isinstance(bridge.get("spec_button"),dict),"Special button unavailable")
    reason=special_execution_reason(current,candidate,target,committed=preparing)
    if reason:
        print(f"[SPEC SKIPPED] Before arming: {reason}; selecting a normal attack now")
        if reason in ('frozen outside weapon reach','target left special range'):
            bot_state['next_spec_after']=time.monotonic()+1.2
        recover_aborted_special(win_rect,current)
        return False
    if candidate.get("special_instant"):
        if current.get('interacting_name')!=target:
            if not human_click_canvas(win_rect,current.get('x'),current.get('y'),allow_queue=True):return False
            current=input_context(win_rect)
            if not special_commit_valid(current,candidate,target) or not maul_followup_ready(current):
                recover_aborted_special(win_rect,current)
                return False
        point=current["spec_button"]
        def instant_guard(latest):
            if not special_commit_valid(latest,candidate,target) or not maul_followup_ready(latest):
                raise InputBlocked("Maul opportunity changed before special click")
        win32_smooth_move_and_click(win_rect,point["x"],point["y"],input_guard=instant_guard)
        bot_state["pending_spec"]=dict(submitted_mono=time.monotonic(),energy=current["spec_energy"],target=target,weapon_id=candidate["id"],
                                      energy_cost=candidate["special_cost"],deadline=time.monotonic()+1.0,instant=True,
                                      return_weapon_id=candidate.get("return_weapon_id"),normal_resume_after=candidate["normal_resume_after"],normal_resume_tick=candidate.get('normal_resume_tick'))
        bot_state.pop('aborted_spec_return',None)
        bot_state["next_spec_after"]=time.monotonic()+1.2
        bot_state["last_action"]="Granite maul special submitted"
        print(f"[MAUL SUBMITTED] One special click; cost={candidate['special_cost']}%; awaiting energy decrease")
        gap=round((time.time()-data.get('attack_animation_ms',0)/1000)*1000)
        print(f"[COMBO TIMING] Observed attack to maul submission={gap}ms; landing/hit tick unconfirmed")
        return True
    bot_state["spec_armed_by_bot"] = True
    if not current.get("spec_enabled"):
        if native_spec:
            virtual.request('spec_state',enabled=True,minimum_energy=candidate['special_cost'],
                            weapon_id=candidate['id'],target=target,phase=current['phase'])
            print(f"[NATIVE SPEC] Enable requested for {candidate['name']} through special orb")
        else:
            click_control_point(win_rect,current["spec_button"])
        current = wait_for_state(win_rect,lambda bridge:bridge.get("spec_enabled") is True,"Special toggle unconfirmed",timeout=0.85)
    if not special_commit_valid(current,candidate,target,committed=preparing):
        print("[SPEC SKIPPED] Armed attack no longer executable; cancelling")
        cancel_owned_special(win_rect)
        recover_aborted_special(win_rect,input_context(win_rect))
        return False
    # Only a successfully submitted target click creates a pending attack.
    if not human_click_canvas(win_rect,current.get("x"),current.get("y"),allow_queue=True):
        cancel_owned_special(win_rect)
        recover_aborted_special(win_rect,input_context(win_rect))
        return False
    remaining = max(0,current.get("attack_interval_ms",2400)/1000-(time.time()-current.get("attack_animation_ms",0)/1000))
    food_remaining=max(0,1.8-(time.time()-bot_state.get("last_eat_time",0)))
    approach_remaining=0.6*max(0,current.get("enemy_distance",1)-1)
    remaining=max(remaining,food_remaining)+approach_remaining
    if current.get('tick_scheduler_version')==1:
        remaining=(tick_scheduler.remaining_ticks(current) or 0)*0.6+approach_remaining
    bot_state["next_spec_after"] = time.monotonic()+6
    bot_state["pending_spec"] = dict(submitted_mono=time.monotonic(),energy=current["spec_energy"],target=target,weapon_id=candidate["id"],return_weapon_id=candidate.get('return_weapon_id'),energy_cost=candidate.get("special_cost",50),deadline=time.monotonic()+min(4,remaining+0.9),prepared_early=preparing,ready_tick=(current.get('game_tick',0)+(tick_scheduler.remaining_ticks(current) or 0)+int(approach_remaining/0.6) if current.get('tick_scheduler_version')==1 else None))
    bot_state.pop('aborted_spec_return',None)
    bot_state["last_attack_time"] = time.time()
    bot_state["last_action"] = f"Special submitted: {candidate['name']}"
    print(f"[SPEC SUBMITTED] {candidate['name']}; cost={candidate.get('special_cost',50)}%; monitoring energy change")
    if preparing:print(f"[SPEC PREQUEUED] {candidate['name']}; recovery_ticks={tick_scheduler.remaining_ticks(current)}; committed through prayer changes; awaiting energy evidence")
    return True


def frozen_overlap(data):
    own,enemy=data.get('self_tile'),data.get('enemy_tile')
    return (data.get('phase')=='COMBAT' and data.get('self_freeze_ticks',0)>0
            and data.get('valid') is True and data.get('target_available') is not False
            and data.get('name') not in (None,'None') and isinstance(own,dict)
            and own==enemy and data.get('enemy_distance')==0)


def overlap_queue_active(data):
    if frozen_overlap(data):return True
    recovery=bot_state.get('overlap_recovery')
    return bool(recovery and data.get('phase')=='COMBAT' and data.get('valid') is True
        and data.get('target_available') is not False and data.get('name')==recovery['target']
        and data.get('my_hp',1)>0 and data.get('enemy_distance')==0
        and data.get('self_tile')==data.get('enemy_tile')==recovery['tile'])


def observe_queued_overlap_attack(data):
    queued=bot_state.get('overlap_observation')
    if not queued:return False
    if data.get('phase')!='COMBAT' or data.get('name')!=queued['target'] or time.time()-queued['submitted']>3:
        bot_state.pop('overlap_observation',None);return False
    if (data.get('attack_animation_target')==queued['target']
            and data.get('attack_animation_ms',0)>queued['baseline']
            and data.get('attack_animation_ms',0)/1000>=queued['submitted']-0.1):
        bot_state.pop('overlap_observation',None)
        if not attack_timing.pending:
            if fight_report.active: fight_report.counts['Overlap attack animations']+=1
            print('[OVERLAP ATTACK OBSERVED] Fresh attack animation; damage unconfirmed')
            return True
    return False


def observe_overlap_failure(detail,state):
    start,end=detail.get('start',{}),detail.get('end',{})
    tile=start.get('self_tile')
    if (isinstance(tile,dict) and start.get('enemy_distance')==0 and end.get('enemy_distance')==0
            and start.get('enemy_tile')==tile==end.get('self_tile')==end.get('enemy_tile')
            and end.get('valid') is True and end.get('name')==detail.get('target')):
        state['overlap_recovery']=dict(target=detail['target'],tile=dict(tile))
        state.pop('attack_retry',None)
        return True
    return False


def frozen_obstruction(data):
    return (data.get('phase')=='COMBAT' and data.get('valid') is True
            and data.get('target_available') is not False and data.get('name') not in (None,'None')
            and data.get('my_hp',0)>0 and data.get('self_freeze_ticks',0)>0
            and data.get('enemy_distance',0)>0 and data.get('enemy_line_of_sight') is False)


def handle_frozen_obstruction(win_rect,data):
    if not frozen_obstruction(data):
        bot_state.pop('obstructed_attack',None);return False
    if bot_state.get('opener_pending'):return False
    if bot_state.get('pending_spec') or bot_state.get('spec_armed_by_bot'):
        process_pending_spec(win_rect)
        if bot_state.get('pending_spec'):return True
    if (healing_needed(data) and time.time()-bot_state.get('last_eat_time',0)>=1.8
            and heal_if_needed(win_rect)):return True
    ensure_protection_prayer(win_rect,data)
    if handle_recovery_gear(win_rect,data,allow_feint=False):return True
    if not prepare_recovery_armour(win_rect,data,weapon_style(dict(name=data.get('weapon_name','')))):return True
    now=time.monotonic();plan=bot_state.get('obstructed_attack')
    # Ignore LOS only to select a weapon and queue the locked target; this does
    # not assert an attack is possible through cover or confirm a hit.
    choices=dict(data,enemy_line_of_sight=True)
    choices.update({k:[i for i in data.get(k,[]) if i.get('equip_slot')!=3 or weapon_style(i) in ('RANGED','MAGIC')]
                    for k in ('equipment','inventory')})
    weapon=next((i for i in available_items(choices) if plan and plan.get('target')==data['name']
                 and i.get('id')==plan.get('weapon') and usable_weapon(choices,i)),None)
    if weapon is None:
        weapon=choose_weapon(choices,allow_magic=magic_preparation_allowed(data))
        if weapon is None:
            bot_state['last_action']='Frozen behind cover; no usable ranged/magic weapon'
            return True
        plan=dict(target=data['name'],weapon=weapon['id'],last_click=-100)
        bot_state['obstructed_attack']=plan
    if now-plan['last_click']<0.6:return True
    if not equip_loadout(win_rect,weapon,weapon_style(weapon),data['name'],essential_only=True):return True
    if weapon_style(weapon)=='MAGIC':prepare_magic_attack(win_rect)
    current=input_context(win_rect)
    if current.get('name')!=plan['target'] or not frozen_obstruction(current):return False
    def guard(latest):
        if (not frozen_obstruction(latest) or latest.get('name')!=plan['target']
                or latest.get('weapon_name')!=weapon['name']
                or latest.get('enemy_distance',99)>weapon_reach(weapon)
                or (weapon_style(weapon)=='MAGIC' and not (latest.get('ice_barrage_selected') or latest.get('blood_barrage_selected')))):
            raise InputBlocked('Obstructed target queue changed before click')
    guard(current)
    bot_state.pop('aborted_spec_return',None)
    win32_smooth_move_and_click(win_rect,current.get('x'),current.get('y'),attack=True,
                               target_name=plan['target'],input_guard=guard)
    plan['last_click']=time.monotonic()
    bot_state['last_action']='Frozen: opponent behind cover; ranged/magic target queued'
    log_limited('obstructed-queue',f"[COVER QUEUE] {weapon['name']}; locked target={plan['target']}; line of sight blocked; hit unconfirmed",2)
    return True


def handle_frozen_overlap(win_rect,data):
    if not overlap_queue_active(data):
        bot_state.pop('overlap_target',None)
        bot_state.pop('overlap_recovery',None)
        return False
    if bot_state.get('pending_spec'):return False
    if bot_state.get('spec_armed_by_bot'):
        process_pending_spec(win_rect)
        return True
    target=data['name']
    if bot_state.get('overlap_target')!=target:
        bot_state['overlap_target']=target
        bot_state.pop('overlap_last_click',None)
    # Emergency healing remains available; optional gear, boosts and specials do
    # not replace this short target-click loop. A queued click is not a hit.
    if healing_needed(data) and heal_if_needed(win_rect):return True
    # Keep the step-out queue path free of optional armour work. Essential
    # weapon/ammo selection below still applies; ordinary armour reconciles
    # after this overlap window releases.
    now=time.monotonic()
    if now-bot_state.get('overlap_last_click',-100)<0.3:return True
    if not attack_timing.due(data,time.time(),bot_state.get('last_eat_time',0)):return True
    ensure_protection_prayer(win_rect,data)
    reserve_attack_preparation(bot_state,now)
    current=input_context(win_rect)
    if not overlap_queue_active(current) or current.get('name')!=target:return True
    recovery=bot_state.get('overlap_recovery')
    if recovery and not recovery.get('prepared') and not frozen_overlap(current):
        weapon=choose_weapon(current,allow_magic=False)
        if weapon is not None:
            if not equip_loadout(win_rect,weapon,weapon_style(weapon),target,essential_only=True):return True
            recovery['prepared']=True
            current=input_context(win_rect)
            if not overlap_queue_active(current) or current.get('name')!=target:return True
    counter=overlap_counter_weapon(current,bot_state,now)
    if counter is not None:
        if weapon_style(counter)=='RANGED':
            for item in choose_armour(current,'RANGED',counter):
                if item.get('equip_slot')==13:equip_observed_item(win_rect,item)
        equip_observed_item(win_rect,counter)
        bot_state['overlap_switch_at']=time.monotonic()
        current=input_context(win_rect)
        if not overlap_queue_active(current) or current.get('name')!=target:return True
    # Keep one weapon until the opponent consistently protects its style.
    if weapon_style(dict(name=current.get('weapon_name',''))) not in ('MELEE','RANGED','MAGIC','SPEC'):
        bot_state['last_action']='Waiting with current weapon under opponent'
        return True
    if current.get('spec_enabled'):
        bot_state['last_action']='Special selected; waiting for opponent to step out'
        return True
    if not current.get('weapon_requires_spell') and current.get('widget_selected'):
        ensure_inventory_open(win_rect)
    prepare_magic_attack(win_rect)
    def guard(latest):
        if not overlap_queue_active(latest) or latest.get('name')!=target:
            raise InputBlocked('Opponent stepped out; returning to normal attack checks')
        if latest.get('spec_enabled'):raise InputBlocked('Special changed during overlap queue')
        if latest.get('weapon_requires_spell') and not (latest.get('ice_barrage_selected') or latest.get('blood_barrage_selected')):
            raise InputBlocked('Ice Barrage selection cleared during overlap; refusing staff melee click')
    if win32_smooth_move_and_click(win_rect,current['x'],current['y'],attack=True,target_name=target,input_guard=guard):
        held=next((i for i in current.get('equipment',[]) if i.get('equip_slot')==3),None)
        if held is not None and current.get('tick_scheduler_version')==1:
            bot_state['overlap_exit_commit']=dict(target=target,weapon_id=held['id'],
                until_tick=current['game_tick']+2,baseline=current.get('attack_animation_ms',0))
        if not bot_state.get('overlap_observation'):
            bot_state['overlap_observation']=dict(target=target,baseline=current.get('attack_animation_ms',0),submitted=time.time())
        bot_state['overlap_last_click']=time.monotonic()
        bot_state['last_action']='Queuing attack for opponent step-out'
        log_limited('overlap-queue','[OVERLAP QUEUE] Locked opponent clicked; waiting for an actual attack animation',2)
    return True


def handle_instant_followup(win_rect,data):
    if (data.get('phase')!='COMBAT' or data.get('valid') is not True
            or data.get('target_available') is False or attack_timing.pending
            or bot_state.get('pending_spec') or bot_state.get('opener_pending')
            or healing_needed(data)):
        return False
    observed=max(data.get('timestamp_ms',0),data.get('control_observed_ms',0))
    age=observed-data.get('attack_animation_ms',0)
    if data.get('attack_animation_target')!=data.get('name') or not 0<=age<=600:return False
    candidate=special_candidate(data,instant_only=True)
    if candidate is None:return False
    return attempt_special(win_rect,data,instant_only=True)


def retry_unconfirmed_attack(win_rect,data):
    retry=bot_state.get('attack_retry')
    if not retry:return False
    if (time.monotonic()>retry['until'] or data.get('phase')!='COMBAT'
            or data.get('valid') is not True or data.get('target_available') is False
            or data.get('name')!=retry['target'] or data.get('weapon_name')!=retry['weapon']
            or data.get('attack_animation_ms',0)>retry['baseline']
            or data.get('enemy_prayer')==weapon_style(dict(name=retry['weapon']))
            or not can_attack_from_position(data,dict(name=retry['weapon']))):
        bot_state.pop('attack_retry',None)
        return False
    if healing_needed(data) or bot_state.get('pending_spec'):
        bot_state.pop('attack_retry',None)
        return False
    if attack_timing.pending:return False
    if not attack_timing.due(data,time.time(),bot_state.get('last_eat_time',0)):
        return True  # Preserve this prepared weapon through the remaining recovery.
    prepare_magic_attack(win_rect)
    current=input_context(win_rect)
    check_same_opponent(current,retry['target'])
    if current.get('weapon_name')!=retry['weapon']:
        bot_state.pop('attack_retry',None);return False
    if human_click_canvas(win_rect,current.get('x'),current.get('y')):
        attack_timing.submit(current,time.time(),bot_state.get('last_eat_time',0))
        bot_state.pop('attack_retry',None)
        print('[ATTACK RETRY] Reissued prepared attack before optional setup; hit unconfirmed')
        return True
    return False


def magic_preparation_allowed(data):
    now=time.monotonic()
    if now<bot_state.get('magic_retry_after',0):return False
    brew_healing=(choose_food(data.get('inventory',[])) is None
        and any(str(i.get('name','')).lower().startswith('saradomin brew(') and i.get('quantity',0)>0 for i in data.get('inventory',[]))
        and data.get('my_hp',99)<=80)
    recovering=now-bot_state.get('last_brew_time',-100)<4
    # Keep a usable ranged/melee attack while brews repeatedly drain Magic.
    if data.get('phase')=='COMBAT' and (brew_healing or recovering) and choose_weapon(data,allow_magic=False) is not None:
        return False
    return True


def prepare_combat_attack(win_rect):
    reserve_attack_preparation(bot_state,time.monotonic())
    data = input_context(win_rect)
    if data.get("switch_version") != 1:
        raise InputBlocked("Restart runClient for faster equipment observations")
    check_same_opponent(data,data.get("name"))
    if not bot_state.get("opener_pending") and attempt_special(win_rect,data):
        return True
    data = input_context(win_rect)
    weapon = cycle_weapon(data,bot_state,time.monotonic(),allow_magic=magic_preparation_allowed(data),chooser=committed_weapon)
    if weapon is None:
        details=dict(target=data.get('name'),distance=data.get('enemy_distance'),frozen=data.get('self_freeze_ticks'),
            line_of_sight=data.get('enemy_line_of_sight'),melee_reachable=data.get('enemy_melee_reachable'),
            magic_level=data.get('skills',{}).get('magic',{}).get('boosted'),allow_magic=magic_preparation_allowed(data),
            weapons=[dict(name=i.get('name'),reach=weapon_reach(i),position=can_attack_from_position(data,i),
                          inventory_fits=equipment_fits(data,i),usable=usable_weapon(data,i))
                     for i in available_items(data) if i.get('equip_slot')==3],
            ammo=[dict(name=i.get('name'),quantity=i.get('quantity')) for i in available_items(data) if i.get('equip_slot')==13])
        log_limited('no-attack-options','[ATTACK OPTIONS BLOCKED] '+json.dumps(details,ensure_ascii=True),1)
        if data.get("self_freeze_ticks",0)>0:
            raise InputBlocked("Frozen: no usable weapon has range and line of sight; waiting for target movement or thaw")
        raise InputBlocked("No usable recognised weapon in the live loadout")
    style = weapon_style(weapon)
    if (data.get('self_tile') is not None and data.get('self_tile')==data.get('enemy_tile')
            and data.get('self_freeze_ticks',0)<=0 and data.get('enemy_freeze_estimated_ticks',0)>=5
            and style in ('MELEE','RANGED')):
        # Launch the under-player attack without waiting for optional armour/prayer batches.
        # Compatible ammunition remains essential when changing ranged weapons.
        if style=='RANGED':
            for item in choose_armour(data,style,weapon):
                if item.get('equip_slot')==13:equip_observed_item(win_rect,item)
        equip_observed_item(win_rect,weapon)
        bot_state['my_style']=style
        return False
    if data.get("self_freeze_ticks",0)>0:
        equip_observed_item(win_rect,weapon)
        bot_state["my_style"]=style
        log_limited("frozen-commit",f"[FROZEN ATTACK] Holding {weapon['name']}; opponent distance={data.get('enemy_distance')}",3)
        return False
    if not equip_loadout(win_rect,weapon,style,data.get("name"),essential_only=True):
        return True
    return False


def attack_preparation_window(data,minimum):
    if data.get('tick_scheduler_version')==1:
        return (data.get('phase')=='COMBAT' and not data.get('spec_enabled') and not data.get('widget_selected')
                and tick_scheduler.preparation_window(data,minimum))
    food_remaining=data.get('food_attack_ready_ms',0)/1000-time.time()
    return boost_window(data,time.time(),minimum=minimum) or (
        data.get('phase')=='COMBAT' and food_remaining>=minimum
        and not data.get('spec_enabled') and not data.get('widget_selected'))


def prepare_spell_for_next_tick(win_rect,data):
    if (data.get('tick_scheduler_version')!=1 or tick_scheduler.remaining_ticks(data)!=1
            or data.get('phase')!='COMBAT' or data.get('valid') is not True
            or data.get('target_available') is False or data.get('my_hp',0)<=0
            or attack_timing.pending or bot_state.get('pending_spec') or (data.get('ice_barrage_selected') or data.get('blood_barrage_selected'))
            or weapon_style(dict(name=data.get('weapon_name','')))!='MAGIC'
            or not barrage_ready(data) or not magic_preparation_allowed(data)
            or not can_attack_from_position(data,dict(name=data.get('weapon_name','')))):
        return False
    prepare_magic_attack(win_rect)
    return True


def tick_combat_event(stage,data,reason):
    event=tick_combat_plan.event(stage,data,reason)
    if event:
        event['attack_interval_ms']=data.get('attack_interval_ms')
        print('[TICK ENGINE] '+json.dumps(event,ensure_ascii=True))
        fight_report.record_timing('tick',event)


def release_normal_plan_for_queue():
    bot_state.pop('los_cover_plan',None)
    tick_combat_plan.reset()
    bot_state.pop('frozen_weapon_lock',None)
    bot_state.pop('attack_cycle_weapon',None)


def choose_tick_weapon(data):
    commit=bot_state.get('overlap_exit_commit')
    if commit:
        valid=(data.get('self_freeze_ticks',0)>0 and data.get('name')==commit['target']
               and data.get('game_tick',-1)<=commit['until_tick']
               and data.get('attack_animation_ms',0)<=commit['baseline'])
        held=next((i for i in available_items(data) if valid and i.get('id')==commit['weapon_id']
                   and i.get('equipped') and weapon_style(i) in ('MELEE','RANGED','MAGIC') and usable_weapon(data,i)),None)
        if held is not None:return held
        bot_state.pop('overlap_exit_commit',None)
    base=committed_weapon(data,bot_state,allow_magic=magic_preparation_allowed(data))
    return combat_recovery.varied_choice(base,data,allow_magic=magic_preparation_allowed(data))


def select_tick_weapon(data):
    # A brew can invalidate a previously committed staff before the level update arrives.
    plan=tick_combat_plan.plan
    if plan and not magic_preparation_allowed(data):
        held=next((i for i in available_items(data) if i.get('id')==plan['weapon_id']),None)
        if held and weapon_style(held)=='MAGIC':tick_combat_plan.reset()
    return tick_combat_plan.select(data,choose_tick_weapon)


def submit_recovery_armour(win_rect,data,items,kind):
    ensure_inventory_open(win_rect)
    for item in items:
        current=input_context(win_rect)
        live=next((i for i in current.get('inventory',[]) if i.get('id')==item['id']),None)
        if live is None:continue
        if tick_scheduler.remaining_ticks(current)<(4 if kind=='tank' else 1):break
        if not equipment_fits(current,live):continue
        submit_equipment_item(win_rect,live,current,reason=kind)
    print(f"[RECOVERY ARMOUR] {kind}; items={[i.get('name') for i in items]}; confirmation pending")


def handle_recovery_gear(win_rect,data,cover=None,allow_feint=True):
    if (data.get('phase')!='COMBAT' or data.get('valid') is not True or data.get('target_available') is False
            or data.get('recovery_gear_version')!=1 or data.get('attack_animation_target')!=data.get('name')
            or data.get('attack_animation_ms',0)<=0 or attack_timing.pending
            or bot_state.get('opener_pending') or bot_state.get('pending_spec') or bot_state.get('spec_armed_by_bot')
            or bot_state.get('pending_food') or healing_needed(data) or data.get('widget_selected')):return False
    remaining=tick_scheduler.remaining_ticks(data)
    if remaining is None or remaining<3:return False
    key=combat_recovery.cycle(data)
    if not allow_feint:bot_state.pop('recovery_feint',None)
    feint=bot_state.get('recovery_feint')
    if feint:
        if feint['cycle']!=key:bot_state.pop('recovery_feint',None)
        elif data['game_tick']<=feint['tick'] and remaining>=3:return True
        else:bot_state.pop('recovery_feint',None)  # Normal committed preparation restores it now.
    if (data.get('attack_animation_id') in combat_recovery.MAGIC_ANIMATIONS and remaining>=4
            and data.get('attack_animation_target')==data.get('name') and bot_state.get('tank_cycle')!=key):
        bot_state['tank_cycle']=key
        items=combat_recovery.tank_items(data)
        if items:
            bot_state['tank_armour_slots']={i['equip_slot'] for i in items}
            bot_state['tank_armour_target']=data['name']
            submit_recovery_armour(win_rect,data,items,'tank')
            bot_state['tank_pending_until']=time.monotonic()+0.8
            return True
    if time.monotonic()<bot_state.get('tank_pending_until',0):return False
    if not allow_feint:return False
    if remaining>=4 and bot_state.get('feint_cycle')!=key:
        bot_state['feint_cycle']=key
        view=los_cover.attack_view(data,cover) if cover else data
        planned=select_tick_weapon(view)
        if planned is None:return False
        fake=combat_recovery.feint_weapon(data,planned)
        if fake:
            ensure_inventory_open(win_rect);current=input_context(win_rect)
            if tick_scheduler.remaining_ticks(current)<4:return False
            live=next((i for i in current.get('inventory',[]) if i.get('id')==fake['id']),None)
            if live is None:return False
            submit_equipment_item(win_rect,live,current,reason='feint')
            bot_state['recovery_feint']=dict(cycle=key,tick=current['game_tick'])
            tick_combat_plan.plan['prepared']=False
            print(f"[COMBAT FEINT] {fake['name']}; restore committed {planned['name']} before launch; no special toggle")
            return True
    return False


def prepare_recovery_armour(win_rect,data,style):
    if style not in ('MELEE','RANGED','MAGIC'):return True
    slots=bot_state.get('tank_armour_slots')
    if not slots or bot_state.get('tank_armour_target')!=data.get('name'):return True
    remaining=tick_scheduler.remaining_ticks(data)
    if remaining is None or remaining>4:return True  # Reserve enough time to restore damage gear.
    # Optional armour must never own the launch window, including an overdue attack.
    if remaining<=1:return True
    if not action_budget.optional_fits(data):return True
    if time.monotonic()<bot_state.get('tank_pending_until',0):return False
    items=combat_recovery.damage_armour(data,style,slots)
    if not items:return True
    request=(combat_recovery.cycle(data),style,tuple(sorted(i['id'] for i in items)))
    if bot_state.get('damage_armour_attempt')==request:
        return time.monotonic()>=bot_state.get('damage_armour_pending_until',0)
    if time.monotonic()<bot_state.get('damage_armour_pending_until',0):return False
    bot_state['damage_armour_attempt']=request
    submit_recovery_armour(win_rect,data,items,'attack')
    bot_state['damage_armour_pending_until']=time.monotonic()+0.65
    return False


def prepare_optional_armour(win_rect,data,style,weapon,plan):
    # Reconcile body and legs during recovery, with a fresh deadline/target
    # check before each submission. No equipment-observation wait on this path.
    attempted=plan.setdefault('armour_attempted',set())
    submitted=False
    for _ in range(2):
        current=input_context(win_rect)
        if (current.get('name')!=plan['target'] or current.get('valid') is not True
                or healing_needed(current) or bot_state.get('pending_food')
                or current.get('widget_selected') or not action_budget.optional_fits(current)):
            break
        if len(attempted)>=2:break
        armour=choose_armour(current,style,weapon)
        armour=sorted(armour,key=lambda i:0 if i.get('equip_slot') in (4,7) else 1)
        item=next((i for i in armour if i['id'] not in attempted and equipment_fits(current,i)),None)
        if item is None:break
        ensure_inventory_open(win_rect)
        # Opening a tab can use the remaining preparation window.
        current=input_context(win_rect)
        if (current.get('name')!=plan['target'] or current.get('valid') is not True
                or healing_needed(current) or current.get('widget_selected')
                or not action_budget.optional_fits(current)):break
        live=next((i for i in current.get('inventory',[]) if i.get('id')==item['id']),None)
        if live is None or not equipment_fits(current,live):break
        attempted.add(item['id'])
        submit_equipment_item(win_rect,live,current,reason='recovery loadout')
        submitted=True
    return submitted


def optional_armour_window(data,style):
    remaining=tick_scheduler.remaining_ticks(data)
    if remaining is None or remaining<4:return False
    if not action_budget.optional_fits(data):return False
    slots=bot_state.get('tank_armour_slots')
    if slots and bot_state.get('tank_armour_target')==data.get('name'):
        if combat_recovery.damage_armour(data,style,slots):return False
    return True


def prepare_cover_attack(win_rect,data,cover):
    remaining=tick_scheduler.remaining_ticks(data)
    if (los_cover.same(data.get('self_tile'),cover['cover']) and remaining in (3,4)
            and special_candidate(data) is not None
            and special_readiness_reason(data,bot_state,time.time(),time.monotonic(),preparing=True) is None
            and tick_combat_plan.reserve_special(data)):
        if attempt_special(win_rect,data,preparing=True):
            print('[LOS PREPARE SPECIAL] Existing special sequence queued while still behind cover')
            return False
        data=input_context(win_rect)
    view=los_cover.attack_view(data,cover)
    weapon=select_tick_weapon(view)
    if weapon is None:
        bot_state['last_action']='Behind cover; no usable attack from cover edge'
        return False
    plan=tick_combat_plan.plan;style=weapon_style(weapon)
    if not plan['prepared'] or not any(i.get('id')==weapon['id'] for i in data.get('equipment',[])):
        print(f"[LOS PREPARE] tick={data.get('game_tick')}; {weapon['name']}; essential gear before leaving cover")
        if not equip_loadout(win_rect,weapon,style,plan['target'],essential_only=True):return False
        data=input_context(win_rect)
        if not any(i.get('id')==weapon['id'] for i in data.get('equipment',[])):return False
        plan['prepared']=True
    cover.update(weapon_id=weapon['id'],style=style,expose_ticks=2)
    hidden=los_cover.same(data.get('self_tile'),cover['cover'])
    # Reconcile both core armour slots while hidden; keep all work off step-out.
    remaining=tick_scheduler.remaining_ticks(data)
    if hidden and not bot_state.get('pending_food') and not data.get('widget_selected'):
        swapped=prepare_optional_armour(win_rect,data,style,weapon,plan)
        data=input_context(win_rect)
        remaining=tick_scheduler.remaining_ticks(data)
        if not swapped and optional_armour_window(data,style) and not plan.get('optional_done'):
            if data.get('my_hp',0)>65 and missing_boosts(data,style):
                if ensure_offensive_prayers(win_rect,style):plan['optional_done']=True
            elif handle_potions(win_rect,data):plan['optional_done']=True
            data=input_context(win_rect)
    if style=='MAGIC':
        if bot_state.get('tank_armour_slots') and bot_state.get('tank_armour_target')==data.get('name') and tick_scheduler.remaining_ticks(data)>3:return False
        if not hidden:return False  # Spell selection happens after the ground walk, in cover.
        prepare_magic_attack(win_rect)
        data=input_context(win_rect)
        if not (data.get('ice_barrage_selected') or data.get('blood_barrage_selected')):return False
    elif data.get('widget_selected'):
        ensure_inventory_open(win_rect);data=input_context(win_rect)
    if not plan.get('cover_ready_logged'):
        print(f"[LOS READY] tick={data.get('game_tick')}; {weapon['name']}; next attack committed before exposure")
        plan['cover_ready_logged']=True
    return True


def handle_los_cover(win_rect,data,allow_start=False):
    if not LOS_ENABLED:return False
    plan=bot_state.get('los_cover_plan')
    if bot_state.get('opener_pending') or bot_state.get('pending_spec') or bot_state.get('spec_armed_by_bot'):
        if plan:print('[LOS RELEASE] Opening/special sequence owns combat')
        bot_state.pop('los_cover_plan',None);return False
    if plan is None and allow_start and not attack_timing.pending and data.get('game_tick',-1)>=bot_state.get('los_retry_after_tick',-1):
        plan=los_cover.new_plan(data)
        if plan:
            bot_state['los_cover_plan']=plan
            pair=los_cover.pair_for(data,plan)
            print(f"[LOS PLAN] tick={data.get('game_tick')}; target={plan['target']}; approach_steps={len(pair.get('approach',[]))}; weapon_id={plan['weapon_id']}")
        elif data.get('phase')=='COMBAT':log_limited('los-wait','[LOS WAIT] '+los_cover.start_reason(data),3)
    if plan is None:return False
    pending=plan.get('pending')
    if pending and los_cover.same(data.get('self_tile'),pending['destination']):
        print(f"[LOS ARRIVED] tick={data.get('game_tick')}; target={plan['target']}; tile={pending['destination']}")
    queued=plan.get('queued_exit')
    if queued:
        observed=(data.get('attack_animation_target')==plan['target'] and data.get('attack_animation_ms',0)>queued['baseline'])
        if observed:
            plan.pop('queued_exit',None);plan['pending']=None
            if not los_cover.same(data.get('self_tile'),plan['attack']) and not los_cover.same(data.get('self_tile'),plan['cover']):
                replacement=los_cover.new_plan(data)
                if replacement:bot_state['los_cover_plan']=replacement;plan=replacement
                else:bot_state.pop('los_cover_plan',None);return False
        elif attack_timing.pending:
            if not los_cover.same(data.get('self_tile'),plan['cover']) and data.get('enemy_line_of_sight') is True and plan.get('pending'):
                print(f"[LOS ARRIVED] tick={data.get('game_tick')}; actor step-out observed; actual tile={data.get('self_tile')}")
                plan['pending']=None
            if healing_urgent(data) and time.time()-bot_state.get('last_eat_time',0)>=1.8 and heal_if_needed(win_rect):return True
            ensure_protection_prayer(win_rect,data)
            bot_state['last_action']='Prepared attack queued from cover; awaiting actual attack'
            return True
        else:
            plan.pop('queued_exit',None);plan['pending']=None
            print('[LOS QUEUE RELEASE] No attack confirmed; rechecking current cover/attack position')
    action,reason=los_cover.decision(data,plan)
    if action=='release':
        bot_state.pop('los_cover_plan',None)
        print(f'[LOS RELEASE] {reason}; normal combat resumes')
        return False
    if action=='attack':return False
    if healing_needed(data) and (action not in ('hide','approach') or healing_urgent(data)) and time.time()-bot_state.get('last_eat_time',0)>=1.8 and heal_if_needed(win_rect):
        if los_cover.same(data.get('self_tile'),plan['cover']):print('[LOS HEAL] Healing submitted behind cover; reconsider return after confirmation')
        return True
    ensure_protection_prayer(win_rect,data)
    hidden=los_cover.same(data.get('self_tile'),plan['cover'])
    moving=plan.get('pending') and plan['pending'].get('kind') in ('hide','approach')
    if hidden and handle_brew_recovery(win_rect,data):return True
    if (hidden or moving) and handle_recovery_gear(win_rect,data,plan):return True
    if (hidden or moving) and action in ('hold','expose'):
        if not prepare_cover_attack(win_rect,data,plan):return True
        data=input_context(win_rect)
        action,reason=los_cover.decision(data,plan)
        if action=='release':
            bot_state.pop('los_cover_plan',None);print(f'[LOS RELEASE] {reason}; normal combat resumes');return False
    if action=='attack':return False
    if action=='expose' and hidden:
        current=input_context(win_rect)
        if healing_needed(current) and time.time()-bot_state.get('last_eat_time',0)>=1.8 and heal_if_needed(win_rect):
            print('[LOS HEAL] Healing submitted behind cover; reconsider return after confirmation');return True
        checked,reason=los_cover.decision(current,plan)
        if checked=='release':bot_state.pop('los_cover_plan',None);return False
        if checked!='expose':return True
        if attack_timing.pending or bot_state.get('pending_food'):return True
        if not tick_combat_plan.plan or not tick_combat_plan.plan.get('prepared'):return True
        if not any(i.get('id')==tick_combat_plan.plan['weapon_id'] for i in current.get('equipment',[])):return True
        if plan['style']=='MAGIC' and not (current.get('ice_barrage_selected') or current.get('blood_barrage_selected')):return True
        tick_combat_plan.refresh_deadline(current)
        if not tick_combat_plan.can_launch(current,lead_ticks=2):return True
        if human_click_canvas(win_rect,current.get('x'),current.get('y'),allow_queue=True,expected_weapon_id=tick_combat_plan.plan['weapon_id'],launch_plan=dict(tick_combat_plan.plan),queue_lead=2):
            tick_combat_plan.launched(current);attack_timing.submit(current,time.time(),bot_state.get('last_eat_time',0))
            plan['queued_exit']=dict(baseline=current.get('attack_animation_ms',0),tick=current['game_tick'])
            plan['pending']=dict(destination=dict(plan['attack']),tick=current['game_tick'],kind='actor_exit')
            bot_state['last_action']='Attacking from prepared cover position'
            print(f"[LOS EXPOSE] tick={current['game_tick']}; prepared actor attack queued from cover; movement/attack unconfirmed")
            tick_combat_event('LAUNCH',current,'weapon/spell prepared behind cover; actor click paths out for launch')
        return True
    if action=='hold':
        bot_state['last_action']='Behind cover; preparing next attack window'
        return True
    ensure_inventory_open(win_rect)  # Clear spell selection before a ground action.
    current=input_context(win_rect)
    checked,reason=los_cover.decision(current,plan)
    if checked=='release':
        bot_state.pop('los_cover_plan',None)
        print(f'[LOS RELEASE] {reason}; normal combat resumes')
        return False
    if checked=='hold':
        bot_state['last_action']='Recovering behind cover'
        return True
    if checked!=action:return False
    # Prayer/tab work can take a client tick. Recheck HP at the last fresh
    # snapshot before stepping out; damage during that work must heal in cover.
    if (action=='expose' and los_cover.same(current.get('self_tile'),plan['cover'])
            and healing_needed(current) and time.time()-bot_state.get('last_eat_time',0)>=1.8
            and heal_if_needed(win_rect)):
        print('[LOS HEAL] Healing submitted behind cover; reconsider return after confirmation')
        return True
    pair=los_cover.pair_for(current,plan)
    destination=los_cover.approach_destination(current,pair) if action=='approach' else pair['cover' if action=='hide' else 'attack']
    planned=dict(kind=action,target=plan['target'],origin=current['self_tile'],enemy=plan['enemy'],
                 attack=pair['attack'],cover=pair['cover'],destination=destination)
    try:
        virtual.request('los_walk',phase='COMBAT',planned=planned)
    except InputBlocked:
        bot_state.pop('los_cover_plan',None)
        bot_state['los_retry_after_tick']=current['game_tick']+1
        raise
    plan['pending']=dict(destination=dict(destination),tick=current['game_tick'],kind=action)
    if action=='hide':plan['last_hidden_attack']=current.get('attack_animation_ms',0)
    bot_state['last_action']='Moving toward nearby cover' if action=='approach' else 'Taking nearby cover' if action=='hide' else 'Stepping out for next attack'
    print(f"[LOS {action.upper()}] tick={current['game_tick']}; target={plan['target']}; recovery={tick_scheduler.remaining_ticks(current)}; freeze_estimate={current.get('enemy_freeze_estimated_ticks')}; movement unconfirmed")
    return True


def run_tick_combat(win_rect,data):
    if data.get('tick_scheduler_version')!=1 or data.get('phase')!='COMBAT':
        tick_combat_plan.reset();return False
    if data.get('valid') is not True or data.get('target_available') is False:return False
    if data.get('my_hp',0)<=0:return True
    # This path owns normal preparation/launch. Legacy food and preparation
    # helpers below are not dispatched for a visible tick-mode combat target.
    bot_state.pop('post_food_attack',None)
    bot_state.pop('attack_retry',None)
    if (healing_needed(data) and time.time()-bot_state.get('last_eat_time',0)>=1.8
            and (healing_urgent(data) or not defer_food_for_spec(data,bot_state,time.monotonic()))):
        if heal_if_needed(win_rect):
            tick_combat_event('HEAL',data,'food submitted; preserve plan and update recovery deadline')
            data=input_context(win_rect)
    ensure_protection_prayer(win_rect,data)
    data=input_context(win_rect)
    if bot_state.get('pending_spec') or bot_state.get('spec_armed_by_bot'):
        process_pending_spec(win_rect)
        tick_combat_event('SPECIAL',data,'confirm submitted special or finish clearing owned toggle')
        return True
    if attack_timing.pending and not bot_state.get('pending_food'):
        tick_combat_event('CONFIRM',data,'submitted attack awaiting native animation')
        return True
    if magic_restore_needed(data) and handle_potions(win_rect,data):
        tick_combat_event('RESTORE',data,'restoring stats required for a reachable attack');return True
    if bot_state.get('opener_pending'):
        if tick_scheduler.remaining_ticks(data)==0 and handle_opening_attack(win_rect,data):
            if bot_state.get('opening_click_submitted'):
                attack_timing.submit(bot_state.get('opening_submission',{}).get('data',data),time.time(),bot_state.get('last_eat_time',0))
        tick_combat_event('OPENING',data,'opening cast must be observed before normal cycle')
        return True
    remaining=tick_scheduler.remaining_ticks(data)
    if remaining is None:
        tick_combat_event('BLOCKED',data,'missing native tick timing');return True
    # Instant maul follow-ups retain their separate observed-attack window.
    # Ordinary specials are committed during recovery, before normal gear work.
    if remaining in (3,4):
        review=(data.get('name'),data.get('attack_animation_tick'),data.get('attack_animation_ms'))
        if bot_state.get('last_spec_review_cycle')!=review:
            bot_state['last_spec_review_cycle']=review
            reason=special_readiness_reason(data,bot_state,time.time(),time.monotonic(),preparing=True)
            reason=reason or special_status(data) or 'candidate available'
            print(f"[SPEC REVIEW] target={data.get('name')}; HP={data.get('my_hp')}; distance={data.get('enemy_distance')}; frozen={data.get('self_freeze_ticks')}; energy={data.get('spec_energy')}; {reason}")
    if (remaining in (3,4) and special_candidate(data) is not None
            and special_readiness_reason(data,bot_state,time.time(),time.monotonic(),preparing=True) is None
            and tick_combat_plan.reserve_special(data)):
        if attempt_special(win_rect,data,preparing=True):return True
        # Equipping/cancelling a special can advance several client frames.
        # Never continue normal preparation using the pre-special equipment.
        data=input_context(win_rect)
        remaining=tick_scheduler.remaining_ticks(data)
    if remaining==0 and (finishing_opportunity(data) or weapon_style(dict(name=data.get('weapon_name','')))=='SPEC') and attempt_special(win_rect,data):
        tick_combat_plan.reset();return True
    weapon=select_tick_weapon(data)
    if weapon is None:
        tick_combat_event('BLOCKED',data,'no usable attack for current range, freeze, stats or ammunition')
        return True
    plan=tick_combat_plan.plan
    style=weapon_style(weapon)
    if not plan['prepared'] or not any(i.get('id')==weapon['id'] for i in data.get('equipment',[])):
        tick_combat_event('PREPARE',data,'equip essential weapon and ammunition for committed cycle')
        if not equip_loadout(win_rect,weapon,style,plan['target'],essential_only=True):return True
        data=input_context(win_rect)
        if not any(i.get('id')==weapon['id'] for i in data.get('equipment',[])):return True
        plan['prepared']=True
        bot_state.pop('aborted_spec_return',None)
    if handle_los_cover(win_rect,data,allow_start=True):return True
    remaining=tick_scheduler.remaining_ticks(data)
    if not bot_state.get('los_cover_plan') and remaining>2 and handle_movement(win_rect,prepare_before_spell=True):
        tick_combat_event('RECOVER',data,'repositioning during attack recovery before spell selection');return True
    # Tank-slot bookkeeping must not exclude damage gear. Prepare the committed
    # loadout before selecting a spell, so tab changes cannot cancel a ready cast.
    if remaining>1 and not data.get('widget_selected'):
        prepare_optional_armour(win_rect,data,style,weapon,plan)
        data=input_context(win_rect)
        remaining=tick_scheduler.remaining_ticks(data)
    if style=='MAGIC' and not (data.get('ice_barrage_selected') or data.get('blood_barrage_selected')):
        prepare_magic_attack(win_rect)
        data=input_context(win_rect)
        remaining=tick_scheduler.remaining_ticks(data)
    if remaining>1:
        plan['ready_tick']=data['game_tick']+remaining
        tick_combat_event('RECOVER',data,'weapon ready; waiting for final launch tick')
        if not bot_state.get('pending_food') and not data.get('widget_selected'):
            swapped=prepare_optional_armour(win_rect,data,style,weapon,plan)
            current=input_context(win_rect)
            if not swapped and optional_armour_window(current,style) and not plan.get('optional_done'):
                if current.get('my_hp',0)>65 and missing_boosts(current,style):
                    if ensure_offensive_prayers(win_rect,style):plan['optional_done']=True
                elif handle_potions(win_rect,current):plan['optional_done']=True
        return True
    if bot_state.get('pending_food') or attack_timing.pending:
        tick_combat_event('FOOD_CONFIRM',data,'consumption not confirmed; no speculative target click');return True
    if style=='MAGIC':prepare_magic_attack(win_rect)
    current=input_context(win_rect)
    check_same_opponent(current,plan['target'])
    # An automatic attack during preparation starts a fresh cycle; do not
    # submit another click against a stale plan or equip a second weapon.
    cycle=(current.get('name'),current.get('attack_animation_tick',-1),current.get('attack_animation_ms',0))
    if cycle!=plan['cycle']:
        tick_combat_event('REPLAN',current,'native attack occurred during preparation');return True
    if not any(i.get('id')==weapon['id'] for i in current.get('equipment',[])):
        plan['prepared']=False;return True
    if not can_attack_from_position(current,weapon):
        tick_combat_event('BLOCKED',current,'freeze or line of sight changed before launch');return True
    tick_combat_plan.refresh_deadline(current)
    if not tick_combat_plan.can_launch(current):return True
    if human_click_canvas(win_rect,current.get('x'),current.get('y'),allow_queue=True,expected_weapon_id=plan['weapon_id'],launch_plan=dict(plan)):
        tick_combat_plan.launched(current)
        attack_timing.submit(current,time.time(),bot_state.get('last_eat_time',0))
        tick_combat_event('LAUNCH',current,f"queued; ticks_to_deadline={plan['ready_tick']-current['game_tick']}; animation and damage unconfirmed")
    return True


def prepare_attack_after_food(win_rect,data):
    plan=bot_state.get('post_food_attack')
    if not plan:return False
    if (data.get('phase')!='COMBAT' or data.get('name')!=plan['target']
            or time.monotonic()-plan['started']>5
            or data.get('attack_animation_ms',0)>plan['baseline']):
        bot_state.pop('post_food_attack',None);return False
    if (data.get('valid') is not True or data.get('target_available') is False
            or data.get('my_hp',0)<=0 or bot_state.get('opener_pending')
            or bot_state.get('pending_spec')):return False
    if (healing_needed(data) and not bot_state.get('pending_food')
            and time.time()-bot_state.get('last_eat_time',0)>=1.8):return False
    if attempt_special(win_rect,data,preparing=True):
        bot_state.pop('post_food_attack',None);return True
    weapon=cycle_weapon(data,bot_state,time.monotonic(),allow_magic=magic_preparation_allowed(data),chooser=committed_weapon)
    if (weapon is None or not can_attack_from_position(data,weapon)
            or data.get('enemy_distance',99)>weapon_reach(weapon)
            or data.get('enemy_line_of_sight') is False):return False
    prepared=(plan.get('prepared_weapon')==weapon['id']
              and any(i.get('id')==weapon['id'] for i in data.get('equipment',[])))
    if not prepared:
        reserve_attack_preparation(bot_state,time.monotonic())
        if not equip_loadout(win_rect,weapon,weapon_style(weapon),plan['target'],essential_only=True):return True
        if weapon_style(weapon)=='MAGIC':prepare_magic_attack(win_rect)
        plan['prepared_weapon']=weapon['id']
    current=input_context(win_rect)
    check_same_opponent(current,plan['target'])
    if current.get('weapon_name')!=weapon.get('name'):return True
    if bot_state.get('pending_food') or attack_timing.pending:return True
    if bot_state.get('last_food_confirmed_mono',-1)<plan['started']:
        bot_state.pop('post_food_attack',None);return False
    if current.get('tick_scheduler_version')==1 and tick_scheduler.remaining_ticks(current)>1:
        return False  # Equipment is ready; don't create a multi-second attack wait.
    if weapon_style(weapon)=='MAGIC':
        prepare_magic_attack(win_rect)
        current=input_context(win_rect)
        check_same_opponent(current,plan['target'])
    if (not can_attack_from_position(current,weapon) or current.get('enemy_distance',99)>weapon_reach(weapon)
            or current.get('enemy_line_of_sight') is False):return False
    if human_click_canvas(win_rect,current.get('x'),current.get('y'),allow_queue=True):
        attack_timing.submit(current,time.time(),bot_state.get('last_eat_time',0))
        bot_state.pop('post_food_attack',None)
        print(f"[POST FOOD QUEUED] {weapon['name']}; recovery_ticks={tick_scheduler.remaining_ticks(current)}; awaiting attack animation")
        return True
    return False


def prepare_next_weapon(win_rect,data):
    if (data.get('phase')!='COMBAT' or data.get('valid') is not True
            or data.get('target_available') is False or data.get('my_hp',0)<=0
            or attack_timing.pending or bot_state.get('pending_spec') or bot_state.get('opener_pending')
            or not attack_preparation_window(data,minimum=1.4)):
        return False
    weapon=cycle_weapon(data,bot_state,time.monotonic(),allow_magic=magic_preparation_allowed(data),chooser=committed_weapon)
    if weapon is None:return False
    if any(i.get('id')==weapon['id'] for i in data.get('equipment',[])):
        if data.get('tick_scheduler_version')!=1 and weapon_style(weapon)=='MAGIC' and not (data.get('ice_barrage_selected') or data.get('blood_barrage_selected')):
            prepare_magic_attack(win_rect)
            return True
        return False
    current=input_context(win_rect)
    if current.get('name')!=data.get('name') or not attack_preparation_window(current,minimum=1.2):return False
    weapon=cycle_weapon(current,bot_state,time.monotonic(),allow_magic=magic_preparation_allowed(current),chooser=committed_weapon)
    if weapon is None or not can_attack_from_position(current,weapon) or current.get('enemy_distance',99)>weapon_reach(weapon):return False
    if any(i.get('id')==weapon['id'] for i in current.get('equipment',[])):return False
    style=weapon_style(weapon)
    if not equip_loadout(win_rect,weapon,style,data.get('name'),essential_only=True):return True
    if style=='MAGIC' and data.get('tick_scheduler_version')!=1:
        current=input_context(win_rect)
        if attack_preparation_window(current,minimum=0.6):prepare_magic_attack(win_rect)
    bot_state['last_action']='Next attack weapon prepared during cooldown'
    return True


def reconcile_combat_armour(win_rect,data):
    if (data.get('phase')!='COMBAT' or data.get('valid') is not True
            or data.get('my_hp',0)<=65 or data.get('self_freeze_ticks',1)>0
            or data.get('enemy_freeze_estimated_ticks',0)>=5
            or data.get('menu_open') or data.get('widget_selected')
            or attack_timing.pending or bot_state.get('pending_spec')
            or not boost_window(data,time.time(),minimum=1.4)):
        return False
    weapon=next((item for item in data.get('equipment',[]) if item.get('equip_slot')==3),None)
    style=weapon_style(weapon or {})
    if style not in ('MELEE','RANGED','MAGIC'):return False
    choices=choose_armour(data,style,weapon)
    if not choices:return False
    fresh=input_context(win_rect)
    check_same_opponent(fresh,data.get('name'))
    if not boost_window(fresh,time.time(),minimum=1.4) or fresh.get('widget_selected'):return False
    equip_observed_item(win_rect,choices[0])
    return True


def prepare_opening_gear(win_rect, bridge):
    if not bot_state.get("opener_pending") or bot_state.get("opening_gear_ready"):
        return False
    weapon = choose_opening_weapon(bridge)
    if weapon is None:
        bot_state["opener_pending"] = False
        print("[OPENING SKIPPED] No recognised magic staff/wand; using normal combat")
        return False
    if equip_loadout(win_rect,weapon,"MAGIC"):
        bot_state["opening_gear_ready"] = True
        print("[OPENING READY] Mage equipment observed; Ice Barrage preferred for first attack")
    return True


def prepare_countdown_cast(win_rect, bridge):
    if bot_state.get("opening_cast_ready") and (bridge.get("ice_barrage_selected") is True
            or bridge.get("selected_spell","").lower()=="ice barrage"):
        return  # Ready means no more tab changes during countdown.
    if not bot_state.get("countdown_potions_done"):
        if handle_potions(win_rect,bridge,preparing=True):
            bot_state["opening_cast_ready"]=False
            return
        if choose_potion(bridge,preparing=True) is not None:
            bot_state["last_action"]="Waiting for next preparation potion dose"
            return
        bot_state["countdown_potions_done"]=True
    if prepare_opening_gear(win_rect,bridge):
        return
    if not bot_state.get("countdown_protection_done"):
        desired=desired_protection(bridge)
        if desired not in ('MELEE','RANGED','MAGIC'):desired='MAGIC'
        ensure_protection_prayer(win_rect,bridge,initial=desired)
        confirmed=input_context(win_rect)
        bot_state['countdown_protection_done']=confirmed.get('my_prayer')==desired
        if not bot_state['countdown_protection_done']:return
    if not bot_state.get("opener_pending"):
        return
    data=input_context(win_rect)
    if not bot_state.get("countdown_boost_done"):
        if missing_boosts(data,"MAGIC"):
            ensure_offensive_prayers(win_rect,"MAGIC")
        bot_state["countdown_boost_done"]=not missing_boosts(input_context(win_rect),'MAGIC')
        if not bot_state['countdown_boost_done']:return
    data=input_context(win_rect)
    selected=data.get("ice_barrage_selected") is True or data.get("selected_spell","").lower()=="ice barrage"
    if not selected:
        if time.monotonic()<bot_state.get("countdown_spell_retry_after",0):
            return
        if bot_state.get("countdown_spell_attempts",0)>=3:
            log_limited("countdown-spell","[COUNTDOWN WAIT] Spell selection interrupted repeatedly; waiting for combat",5)
            return
        bot_state["countdown_spell_retry_after"]=time.monotonic()+1.2
        bot_state["countdown_spell_attempts"]=bot_state.get("countdown_spell_attempts",0)+1
        try:
            prepare_magic_attack(win_rect)
        except InputBlocked as exc:
            if "Ice Barrage widget unavailable" not in str(exc) and "Ice Barrage selection was not confirmed" not in str(exc):
                raise
            bot_state['opening_failures']=bot_state.get('opening_failures',0)+1
            bot_state["opener_pending"]=bot_state['opening_failures']<3
            bot_state["magic_retry_after"]=time.monotonic()+0.3
            bot_state["opening_cast_ready"]=False
            print(f"[OPENING RETRY] {exc}; mage preparation failure {bot_state['opening_failures']}/3")
            return
    data=input_context(win_rect)
    ready=data.get("ice_barrage_selected") is True or data.get("selected_spell","").lower()=="ice barrage"
    if ready and not bot_state.get("opening_cast_ready"):
        print("[COUNTDOWN READY] Preparation finished; Ice Barrage selected; holding until combat")
    bot_state["opening_cast_ready"]=ready
    bot_state["last_action"]="Ice Barrage ready; waiting for combat"


def handle_opening_attack(win_rect, bridge):
    bot_state['opening_click_submitted']=False
    if not bot_state.get("opener_pending") or bridge.get("valid") is not True:
        return False
    weapon = choose_opening_weapon(bridge)
    if weapon is None:
        bot_state["opener_pending"] = False
        return False
    ready=(bot_state.get("opening_cast_ready") and bridge.get("ice_barrage_selected") is True
           and any(item.get("id")==weapon["id"] for item in bridge.get("equipment",[])))
    if not ready:
        if not equip_loadout(win_rect,weapon,"MAGIC",bridge.get("name")):
            return True
        ensure_offensive_prayers(win_rect,"MAGIC")
    try:
        if not ready:
            prepare_magic_attack(win_rect)
    except InputBlocked as exc:
        if "Ice Barrage widget unavailable" not in str(exc) and "Ice Barrage selection was not confirmed" not in str(exc):
            raise
        bot_state['opening_failures']=bot_state.get('opening_failures',0)+1
        bot_state["opener_pending"] = bot_state['opening_failures']<3
        bot_state["magic_retry_after"] = time.monotonic()+0.3
        ensure_inventory_open(win_rect)
        print(f"[OPENING RETRY] {exc}; mage preparation failure {bot_state['opening_failures']}/3")
        return bot_state['opener_pending']
    current = input_context(win_rect)
    if not (current.get('ice_barrage_selected') or current.get('blood_barrage_selected')) or not current.get('weapon_requires_spell'):
        raise InputBlocked('Opening Ice Barrage is not ready; refusing a melee opener')
    if human_click_canvas(win_rect,current.get("x"),current.get("y")):
        bot_state['opening_click_submitted']=True
        bot_state['opening_submission']=dict(target=current.get('name'),baseline=current.get('attack_animation_ms',0),data=current)
        bot_state["engaged_target"] = current.get("name")
        bot_state["last_attack_time"] = time.time()
        bot_state["last_action"] = "Opening Ice Barrage submitted"
        print("[OPENING SUBMITTED] Ice Barrage first attack; freeze outcome unconfirmed")
        return True
    return True  # A fresh cooldown/selection check must not fall through to a melee opener.


def validate_movement_input(data, planned, menu_walk):
    if not move_still_valid(data, planned):
        raise InputBlocked("Movement context changed; walking cancelled")
    if menu_walk and not walk_menu_matches(data, planned["tile"]):
        raise InputBlocked("Walk-here menu does not match the planned tile")


def defer_menu_recovery(error, owner):
    # Manual input and phase changes interrupt cleanup, not the user's run state.
    # Keep ownership so the main loop closes the menu before its next action.
    bot_state['last_action'] = 'Waiting to recover menu'
    log_limited('menu-recovery-'+owner, f'[{owner} MENU WAIT] {error}; retrying with fresh state', 2)


def dismiss_movement_menu(win_rect):
    if not bot_state.get("movement_menu_owned"):
        return
    current = read_target_bridge()
    age = time.time()-current.get("timestamp_ms",0)/1000
    if current.get("schema_version")==2 and -0.25<=age<=1.5 and current.get("menu_open") is False:
        # Crossing a barrier or consuming a key can change phase immediately.
        # A confirmed closed menu needs no further input or phase-specific guard.
        bot_state["movement_menu_owned"] = False
        bot_state.pop("menu_owner",None)
        return
    current = input_context(win_rect)
    point = menu_escape_point(current)
    if point is None:
        raise InputBlocked("Cannot find a safe menu-exit hover point")
    screen_point(current,win_rect,point['x'],point['y'])
    virtual.request('move',x=int(point['x']),y=int(point['y']),phase=current['phase'])
    wait_for_state(win_rect, lambda bridge: bridge.get("menu_open") is False,
                   "Movement menu did not close after pointer exit", timeout=0.8)
    bot_state["movement_menu_owned"] = False
    owner = bot_state.pop("menu_owner", "MOVE")
    print(f"[{owner} MENU CLOSED] Pointer exited the controller menu; no click issued")


def handle_movement(win_rect,prepare_before_spell=False):
    bot_state["attack_from_under"] = False
    if (not MOVEMENT_ENABLED or attack_timing.pending or bot_state.get("pending_spec")
            or time.monotonic()<bot_state.get("movement_pause_until",0)):
        return False
    data = input_context(win_rect)
    if data.get("movement_version") != 3:
        raise InputBlocked("Restart runClient for movement telemetry, or omit --movement")
    style = weapon_style(dict(name=data.get("weapon_name", "")))
    failed = bot_state.get("failed_move_tiles", {})
    now_mono = time.monotonic()
    failed = {tile:expiry for tile,expiry in failed.items() if expiry>now_mono}
    bot_state["failed_move_tiles"] = failed
    planning = dict(data, walk_tiles=[tile for tile in data.get("walk_tiles", []) if (tile["world_x"],tile["world_y"],tile["plane"]) not in failed])
    if prepare_before_spell and (tick_scheduler.remaining_ticks(data) or 0)>=3:
        planning.update(widget_selected=False,ice_barrage_selected=False,blood_barrage_selected=False)
    plan = movement_plan(planning, time.time(), bot_state["last_attack_time"], style)
    if plan is None:
        return False
    if plan["action"] == "attack":
        bot_state["attack_from_under"] = True
        bot_state["last_action"] = "Attack directly from under opponent"
        log_limited("under-attack","[UNDER ATTACK] Clicking opponent directly; no step-out tile click",1)
        return False
    if (plan["action"]=="walk" and not plan["requires_freeze"]
            and time.monotonic()-bot_state.get("last_spacing_move",-100)<1.2):
        return False
    if plan["action"] == "hold":
        bot_state["last_action"] = "Under opponent; awaiting step-out interval"
        return not prepare_before_spell  # Keep preparing gear/spell while safely under.
    if bot_state.get("combat_walk_pending"):
        pending=bot_state["combat_walk_pending"]
        if plan["requires_freeze"] and not pending.get("requires_freeze",False):
            bot_state.pop("combat_walk_pending",None)  # A newly observed freeze supersedes spacing away.
        elif data.get("self_tile")==pending["tile"]:
            print("[MOVE OBSERVED] Reached combat waypoint")
            bot_state.pop("combat_walk_pending",None)
        elif time.monotonic()-pending["started"]<1.2:
            return False  # Poll combat normally; never block attacks waiting for arrival.
        else:
            bot_state.pop("combat_walk_pending",None)
    attack_stamp=data.get("attack_animation_ms",0)
    if (attack_stamp and bot_state.get("last_move_attack_ms")==attack_stamp
            and (not plan["requires_freeze"] or bot_state.get("last_move_requires_freeze",False))):
        return False
    if time.monotonic() < bot_state.get("movement_backoff_until", 0):
        return False
    if time.monotonic()-bot_state.get("last_move_attempt", -100) < 0.9:
        return data.get("self_tile") == data.get("enemy_tile")
    if data.get('widget_selected') or data.get('ice_barrage_selected') or data.get('blood_barrage_selected'):
        ensure_inventory_open(win_rect)
        data=input_context(win_rect)
    planned = dict(tile=plan["tile"], target=planning["name"], origin=planning["self_tile"],
                   enemy=planning["enemy_tile"], requires_freeze=plan["requires_freeze"])
    # Ground positions are viewport/collision checked by Java; this also enforces
    # viewport bounds before opening a menu on a tile occupied by a player.
    screen_point(data, win_rect, planned["tile"]["x"], planned["tile"]["y"], attack=True)
    bot_state["last_move_attempt"] = time.monotonic()
    try:
        print(f"[MOVE] {plan['reason']}; opponent freeze is an estimate")
        if data.get('combat_walk_version')==1:
            latest=input_context(win_rect)
            validate_movement_input(latest,planned,False)
            virtual.request('combat_walk',planned=planned,phase=latest['phase'])
        else:
            bot_state["movement_menu_owned"] = True
            win32_smooth_move_and_click(win_rect, planned["tile"]["x"], planned["tile"]["y"],
                                       button="right", movement=planned)
            current = wait_for_state(win_rect, lambda bridge: walk_menu_matches(bridge, planned["tile"]),
                                     "No matching Walk-here menu entry",timeout=0.45)
            point = current["walk_menu"]
            win32_smooth_move_and_click(win_rect, point["x"], point["y"], movement=planned, menu_walk=True)
        tile = planned["tile"]
        bot_state["combat_walk_pending"]=dict(tile=dict(world_x=tile["world_x"],world_y=tile["world_y"],plane=tile["plane"]),started=time.monotonic(),requires_freeze=plan["requires_freeze"])
        if not plan["requires_freeze"]:
            bot_state["last_spacing_move"]=time.monotonic()
        bot_state["last_move_requires_freeze"]=plan["requires_freeze"]
        bot_state["last_move_attack_ms"]=data.get("attack_animation_ms",0)
        print("[MOVE SUBMITTED] Combat waypoint; checking combat while moving")
        bot_state["last_action"] = plan["reason"]
        bot_state["move_failure_count"] = 0
        return True
    except InputBlocked as exc:
        failures = bot_state.get("move_failure_count", 0)+1
        bot_state["move_failure_count"] = failures
        tile = planned["tile"]
        bot_state.setdefault("failed_move_tiles", {})[(tile["world_x"],tile["world_y"],tile["plane"])] = time.monotonic()+6
        delay = 8 if failures>=3 else 2
        bot_state["movement_backoff_until"] = time.monotonic()+delay
        log_limited("movement-blocked", f"[MOVE SKIPPED] {exc}; trying another tile after {delay}s")
        return False
    finally:
        # Menu cleanup runs after success, timeout, context change, or any error.
        try:
            dismiss_movement_menu(win_rect)
        except InputBlocked as exc:
            defer_menu_recovery(exc,"MOVE")


def observe_loot(data):
    pending = bot_state.get("pending_loot")
    if not pending:
        return
    if (data.get('phase') not in ('LOOTING','NAVIGATING') or data.get('combat_engaged') is True
            or data.get('in_instance') is False or data.get('my_hp',1)<=0):
        bot_state["pending_loot"] = None
        return
    age = time.time()-data.get("timestamp_ms", 0)/1000
    if -0.25 <= age <= 1.5 and key_count(data)<pending["keys"]:
        new_names = [item.get("name", "?") for item in data.get("inventory", []) if item.get("id") not in pending["ids"]]
        print(f"[LOOT OBSERVED] Key count decreased; new inventory items: {', '.join(new_names) or 'none observed yet'}")
        bot_state["pending_loot"] = None
        bot_state["cleanup_before"]=pending.get("gear_before",[])
        bot_state["cleanup_until"]=time.monotonic()+15
        bot_state["post_crate_stage"]="gear"
        bot_state["post_crate_until"]=time.monotonic()+20
        bot_state["cleanup_failures"]=0
        bot_state["cleanup_retry_after"]=0
        bot_state.pop("loot_camera_attempts",None)
        bot_state["last_action"] = "Chest opened; comparing upgraded gear before next attack"


def handle_river_crossing(win_rect,data):
    if ((data.get('phase') not in ('NAVIGATING','LOOTING') or data.get('combat_engaged') is not False) and not damaging_fog(data)
            or data.get('lms_match_active') is not True or not isinstance(data.get('fog_destination'),dict)):
        bot_state.pop('river_cross_pending',None);bot_state.pop('river_rope_pickup_until',None);bot_state.pop('river_rope_waiting_space',None);return False
    now=time.monotonic();pending=bot_state.get('river_cross_pending')
    goal=data['fog_destination']
    if pending:
        if destination_shifted(goal,pending['goal']):
            bot_state.pop('river_cross_pending',None);return False
        if crossing_finished(pending,data):
            bot_state.pop('river_cross_pending',None);bot_state.pop('fog_walk_pending',None)
            fog_recovery.reset()
            print('[RIVER PROGRESS] Moved to crossing side with a new walk route; resuming minimap navigation')
            return False
        if now-pending['started']<10:
            bot_state['last_action']='Crossing river; checking movement'
            return True
        bot_state.pop('river_cross_pending',None)
        bot_state['river_cross_retry_after']=now+4
        log_limited('river-timeout','[RIVER WAIT] Crossing movement unconfirmed; bounded retry scheduled',3)
        return True
    pickup_until=bot_state.get('river_rope_pickup_until',0)
    rope_carried=any(str(i.get('name','')).lower()=='rope' and i.get('quantity',0)>0 for i in data.get('inventory',[]))
    if pickup_until>now and not rope_carried:
        bot_state['last_action']='Taking near-bank rope; preserving crossing route'
        return True
    rock=crossing_candidate(data)
    if rock is None:
        hint=data.get('fog_crossing_hint')
        if ((data.get('fog_route_status')=='blocked' or data.get('fog_crossing_shortcut') is True) and isinstance(hint,dict)
                and hint.get('id')==29102 and hint.get('action')=='Cross-to'):
            key=tuple(hint.get(k) for k in ('world_x','world_y','plane'))
            if bot_state.get('river_camera_key')!=key:
                bot_state.update(river_camera_key=key,river_camera_attempts=0,river_camera_retry_after=0)
            attempts=bot_state.get('river_camera_attempts',0)
            if attempts<3 and now>=bot_state.get('river_camera_retry_after',0):
                bot_state['river_camera_attempts']=attempts+1
                bot_state['river_camera_retry_after']=now+1.0
                direction=recovery_camera_direction(data,attempts)
                hold_camera_arrow(win_rect,direction,duration=0.45 if direction=='up' else 0.9)
                bot_state['last_action']='Looking for river crossing rock'
                print('[RIVER CAMERA] Known crossing rock off-screen; bounded view adjustment')
                return True
        if pickup_until>now and rope_carried:return True
        return False
    key=crossing_key(rock,goal)
    if bot_state.get('river_cross_key')!=key:
        bot_state.update(river_cross_key=key,river_cross_attempts=0,river_cross_retry_after=0,river_rope_attempts=0)
    if bot_state.get('river_cross_attempts',0)>=2:
        bot_state.update(hud_blocked_at=now,hud_notice='River crossing needs attention',last_action='Crossing unsuccessful after two attempts')
        return True
    if now<bot_state.get('river_cross_retry_after',0):return True
    if bot_state.get('spec_armed_by_bot'):cancel_owned_special(win_rect)
    current=input_context(win_rect);fresh=crossing_candidate(current)
    if fresh is None or crossing_key(fresh,current['fog_destination'])!=key:return True
    pickup=bot_state.get('river_rope_pickup_until',0)
    has_rope=any(str(i.get('name','')).lower()=='rope' and i.get('quantity',0)>0 for i in current.get('inventory',[]))
    if pickup and has_rope:
        bot_state.pop('river_rope_pickup_until',None)
        print('[RIVER ROPE OBSERVED] Near-bank rope in inventory; using it on far-side rock')
    elif now<pickup:return True
    if not has_rope and bot_state.get('river_rope_waiting_space'):
        if ground_loot.free_slots(current)>0:
            bot_state.pop('river_rope_waiting_space',None)
            bot_state['river_rope_attempts']=0
            print('[RIVER SPACE OBSERVED] Free slot available; rope pickup retry released')
        else:
            if free_inventory_slot(win_rect,current):return True
            bot_state.update(hud_blocked_at=now,hud_notice='Inventory full: rope needs one free slot',last_action='Inventory full: rope needs one free slot')
            return True
    if not has_rope and bot_state.get('river_rope_attempts',0)>=2:
        bot_state.update(hud_blocked_at=now,hud_notice='Rope pickup not confirmed; crossing needs attention',last_action='Near-bank rope pickup unconfirmed; retry limit reached')
        return True
    try:
        answer=virtual.request('cross',phase=current['phase'],**{k:fresh[k] for k in ('id','scene_x','scene_y','world_x','world_y','plane')})
    except InputBlocked as exc:
        if has_rope and 'connection unavailable' in str(exc).lower():
            bot_state['river_cross_pending']=dict(rock=fresh,origin=current['fog_origin'],goal=current['fog_destination'],started=now)
            bot_state.pop('fog_walk_pending',None)
            print('[RIVER UNCERTAIN] Crossing response timed out; checking arrival before another route')
            return True
        if 'rope' not in str(exc).lower():raise
        if 'empty inventory slot' in str(exc).lower():bot_state['river_rope_waiting_space']=True
        bot_state['river_rope_attempts']=bot_state.get('river_rope_attempts',0)+1
        bot_state['river_cross_retry_after']=now+2
        bot_state['last_action']='River rope unavailable; bounded retry'
        print(f'[RIVER ROPE WAIT] {exc}; backing off instead of repeated clicks')
        if 'outside view' in str(exc).lower() and CAMERA_ENABLED:
            hold_camera_arrow(win_rect,recovery_camera_direction(current,bot_state['river_rope_attempts']-1),duration=0.7)
        return True
    if isinstance(answer,dict) and answer.get('crossing_stage')=='pickup':
        bot_state.pop('fog_walk_pending',None)
        bot_state['river_rope_attempts']=bot_state.get('river_rope_attempts',0)+1
        bot_state['river_rope_pickup_until']=now+6
        bot_state['river_cross_retry_after']=now+0.3
        bot_state['last_action']='Taking rope from reachable river bank'
        print('[RIVER ROPE SUBMITTED] Taking reachable near-bank rope; inventory confirmation pending')
        return True
    bot_state['river_cross_attempts']=bot_state.get('river_cross_attempts',0)+1
    bot_state['river_cross_pending']=dict(rock=fresh,origin=current['fog_origin'],goal=current['fog_destination'],started=time.monotonic())
    bot_state.pop('fog_walk_pending',None)
    bot_state['last_action']='Cross-to Rock submitted; checking arrival'
    print(f"[RIVER SUBMITTED] Cross-to Rock at {fresh['world_x']},{fresh['world_y']}; arrival unconfirmed")
    return True


def handle_damaging_fog(win_rect,data):
    if not damaging_fog(data):return False
    for key in ('pending_loot','crate_approach','post_crate_stage','los_cover_plan'):
        bot_state.pop(key,None)
    if healing_urgent(data) and heal_if_needed(win_rect):return True
    if data.get('self_freeze_ticks',0)>0:
        bot_state['last_action']='Gas danger; frozen, defending until movement is possible'
        return False  # Keep defence/healing/attacks available while movement is impossible.
    ensure_protection_prayer(win_rect,data)
    if handle_fog_navigation(win_rect,data):
        bot_state['last_action']='Escaping toxic gas; crate search suspended'
        return True
    bot_state['last_action']='Gas danger; no verified safety route available'
    return False


def handle_fog_navigation(win_rect, data):
    if not fog_needed(data):
        bot_state.pop("fog_walk_pending",None)
        bot_state.pop('river_cross_pending',None)
        return False
    if data.get("self_freeze_ticks",1)>0:
        bot_state.pop("fog_walk_pending",None)
        log_limited("fog-frozen","[FOG WAIT] Frozen; cannot travel yet",3)
        return False
    if handle_river_crossing(win_rect,data):return True
    now=time.monotonic();origin=data["fog_origin"];goal=data["fog_destination"]
    fog_recovery.observe(goal,origin,now)
    pending=bot_state.get("fog_walk_pending")
    if pending:
        if destination_shifted(goal,pending["goal"]):
            bot_state.pop("fog_walk_pending",None)
        elif waypoint_reached(origin,pending["step"]):
            print(f"[FOG PROGRESS] Reached waypoint; destination distance={data.get('fog_distance')}")
            bot_state.pop("fog_walk_pending",None)
        elif origin!=pending.get("last_position",pending["origin"]):
            pending["last_position"]=origin;pending["last_progress"]=now
            return True  # Continue the existing walk instead of clicking again mid-route.
        elif waypoint_short_arrival(data,pending,now):
            bot_state.pop('fog_walk_pending',None)
            print('[FOG HANDOFF] Walk ended within one tile after observed progress; replanning next segment')
        elif now-pending.get("last_progress",pending["started"])<3:
            return True
        else:
            fog_recovery.failed(pending["step"],now)
            bot_state.pop("fog_walk_pending",None)
            print(f"[FOG STALLED] No movement for three seconds; requested={pending['step']}; actual_destination={data.get('fog_client_destination')}; position={origin}; excluding waypoint and backing off")
    if fog_recovery.failures>=4:
        log_limited("fog-limit","[FOG BLOCKED] Repeated route failures; automatic walking stopped until position or destination changes",5)
        return True
    if fog_recovery.loop_origin is not None:
        if fog_recovery.recover_loop(now):
            print('[FOG RECOVERY] Excluded repeated waypoint targets; retrying the committed route after a short pause')
        else:
            bot_state.update(hud_blocked_at=now,hud_notice='Safety route recovery paused; checking alternatives')
            log_limited("fog-loop","[FOG LOOP HOLD] Repeated route detected; bounded recovery pending",3)
        return True
    if data.get("fog_route_status")=="blocked":
        bot_state.pop('fog_walk_pending',None)
        bot_state.update(hud_blocked_at=time.monotonic(),hud_notice='Safety route blocked; no reachable progress',last_action='Safety route blocked')
        log_limited("fog-blocked",f"[FOG BLOCKED] origin={origin}; raw={data.get('fog_raw_destination')}; goal={goal}; source={data.get('fog_destination_source')}; reachable_tiles={data.get('fog_reachable_tiles')}; goal_loaded={data.get('fog_goal_loaded')}; no loaded collision route",5)
        return True
    if not fog_recovery.can_walk(now) or now<bot_state.get("fog_retry_after",0):return True
    step=fog_step(data,fog_recovery.blocked)
    if step is None:
        log_limited("fog-no-route","[FOG WAIT] No usable minimap waypoint; travel held",5)
        return True
    if bot_state.get("spec_armed_by_bot"):cancel_owned_special(win_rect)
    if attack_timing.pending:
        attack_timing.pending=None;attack_timing.cancelled+=1
    ensure_inventory_open(win_rect)
    data=input_context(win_rect);step=fog_step(data,fog_recovery.blocked)
    if step is None:return True
    goal=data["fog_destination"];origin=data["fog_origin"]
    if fog_recovery.walk_would_repeat(step,origin):
        log_limited("fog-loop","[FOG LOOP STOP] Same waypoint requested three times; stopping travel instead of running back and forth",5)
        return True
    def guard(latest,menu=False):
        if not fog_context_valid(latest,goal,origin,step,menu):raise InputBlocked("Fog route changed before click")
    try:
        latest=input_context(win_rect);guard(latest)
        virtual.request('walk',world_x=step['world_x'],world_y=step['world_y'],plane=step['plane'],phase=latest['phase'])
        fog_recovery.record_walk(step,time.monotonic())
        tile={key:step[key] for key in ("world_x","world_y","plane")}
        started=time.monotonic()
        bot_state["fog_walk_pending"]=dict(goal=goal,origin=origin,step=tile,started=started,last_position=origin,last_progress=started)
        bot_state["last_action"]="Travelling toward fog safe-area marker"
        print(f"[FOG MINIMAP] origin={origin}; destination={goal}; route_steps={data.get('fog_route_steps')}; distance={data.get('fog_distance')}; waypoint={tile}; route_endpoint={data.get('fog_route_endpoint')}; arrival unconfirmed")
        return True
    except InputBlocked as exc:
        bot_state["fog_retry_after"]=time.monotonic()+0.6
        log_limited("fog-input",f"[FOG RETRY] {exc}",2)
        return True



def free_inventory_slot(win_rect,data):
    now=time.monotonic()
    if (not ground_loot.context(data) or data.get('inventory_room_version')!=1
            or ground_loot.free_slots(data)>0 or now<bot_state.get('room_cleanup_retry_after',0)):return False
    pair=inventory_room_pair(data)
    if pair is None:return False
    try:
        ensure_inventory_open(win_rect)
        current=input_context(win_rect)
        if not ground_loot.context(current) or ground_loot.free_slots(current)>0:return False
        fresh=inventory_room_pair(current)
        if fresh!=pair:return False
        old=next(i for i in current['inventory'] if i.get('id')==pair['old_id'])
        virtual.request('cleanup_drop',phase=current['phase'],slot=old['slot'],**pair)
        bot_state['last_action']='Clearing already redundant inventory gear'
        wait_for_state(win_rect,lambda d:not any(i.get('id')==old['id'] for i in d.get('inventory',[])),
                       'Inventory cleanup unconfirmed; no repeated drop',timeout=0.9)
        print(f"[INVENTORY ROOM OBSERVED] Removed {old['name']}; {pair['kind']}; owned replacement retained")
        return True
    except InputBlocked as exc:
        bot_state['room_cleanup_retry_after']=now+15
        log_limited('room-cleanup-kept',f'[INVENTORY ROOM KEPT] {exc}; cleanup backed off',3)
        return False


def handle_ground_loot(win_rect,data):
    now=time.monotonic()
    pending=bot_state.get('ground_pickup_pending')
    if pending:
        observed=sum(i.get('quantity',1) for i in data.get('inventory',[]) if i.get('id')==pending['id'])
        if observed>pending['baseline']:
            bot_state.pop('ground_pickup_pending',None)
            bot_state.update(cleanup_before=pending['before'],cleanup_until=now+12,cleanup_retry_after=0,cleanup_failures=0,
                             ground_cleanup_until=now+12,ground_upgrade_id=pending['id'],ground_upgrade_until=now+8)
            print(f"[GROUND LOOT OBSERVED] {pending['name']}; inventory gain confirmed before any discard")
        elif not ground_loot.context(data) or now>=pending['deadline']:
            bot_state.pop('ground_pickup_pending',None)
            bot_state.setdefault('ground_loot_skips',{})[pending['key']]=now+20
            print('[GROUND LOOT RELEASE] Pickup unconfirmed or combat/safety changed; keeping current gear')
            return False
        else:
            bot_state['last_action']='Picking up nearby equipment upgrade'
            return True
    if not ground_loot.context(data):return False
    upgrade=bot_state.get('ground_upgrade_id')
    if upgrade is not None:
        if now>bot_state.get('ground_upgrade_until',0):bot_state.pop('ground_upgrade_id',None)
        else:
            item=next((i for i in data.get('inventory',[]) if i.get('id')==upgrade),None)
            if item and equipment_fits(data,item):
                try:equip_observed_item(win_rect,item)
                except InputBlocked:
                    bot_state.pop('ground_upgrade_id',None)
                    bot_state['cleanup_until']=0;bot_state['ground_cleanup_until']=0
                    raise
                return True
            if handle_gear_cleanup(win_rect,data):return True
            bot_state.pop('ground_upgrade_id',None)
    skips=bot_state.setdefault('ground_loot_skips',{})
    bot_state['ground_loot_skips']={k:until for k,until in skips.items() if until>now}
    choice=ground_loot.choose(data,bot_state['ground_loot_skips'],require_space=False)
    if choice is None:return False
    item=choice['item'];key=ground_loot.identity(item)
    if ground_loot.free_slots(data)<1:
        # Remove only empty vials or gear superseded by an already-owned keeper.
        # Never discard useful food/gear to make room for an uncollected replacement.
        if free_inventory_slot(win_rect,data):return True
        signature=(item['id'],tuple(sorted((i.get('slot',0),i.get('id',0)) for i in data.get('inventory',[]))),tuple(sorted(i.get('id',0) for i in data.get('equipment',[]))))
        if signature!=bot_state.get('room_review_signature'):
            bot_state['room_review_signature']=signature
            print('[INVENTORY ROOM REVIEW] '+json.dumps(dict(ground_upgrade=item.get('name'),candidate=inventory_room_pair(data),carried=[dict(id=i.get('id'),name=i.get('name'),slot=i.get('slot')) for i in data.get('inventory',[])],equipped=[dict(id=i.get('id'),name=i.get('name')) for i in data.get('equipment',[])])))
        occupied={i.get('equip_slot') for i in data.get('equipment',[])}
        room=next((i for i in data.get('inventory',[]) if i.get('equip_slot') in (0,1,2,4,7,9,10,12)
                   and i['equip_slot'] not in occupied),None)
        if room and equipment_fits(data,room):
            try:equip_observed_item(win_rect,room)
            except InputBlocked:
                bot_state['ground_loot_skips'][key]=now+20
                raise
            return True
        if healing_needed(data) and time.time()-bot_state.get('last_eat_time',0)>=1.8 and heal_if_needed(win_rect):return True
        log_limited('ground-full','[GROUND LOOT SKIPPED] Useful upgrade found, but no safe inventory space',3)
        return False
    ensure_inventory_open(win_rect)
    current=input_context(win_rect)
    if not ground_loot.context(current) or ground_loot.free_slots(current)<1:return False
    live=next((i for i in current.get('ground_loot',[]) if ground_loot.identity(i)==key),None)
    if live is None or not ground_loot.upgrade_reason(current,live):return False
    before=[dict(i) for i in available_items(current)]
    try:
        virtual.request('ground_take',phase=current['phase'],**{k:live[k] for k in ('id','world_x','world_y','plane')})
    except InputBlocked:
        bot_state['ground_loot_skips'][key]=now+10
        raise
    bot_state['ground_pickup_pending']=dict(id=live['id'],name=live['name'],key=key,baseline=sum(i.get('quantity',1) for i in current.get('inventory',[]) if i.get('id')==live['id']),before=before,deadline=time.monotonic()+3)
    bot_state['last_action']='Collecting '+live['name']
    print(f"[GROUND LOOT SUBMITTED] {live['name']}; {choice['reason']}; pickup unconfirmed")
    return True


def handle_gear_cleanup(win_rect,data):
    if (time.monotonic()>bot_state.get("cleanup_until",0)
            or time.monotonic()<bot_state.get("cleanup_retry_after",0)):return False
    pairs=cleanup_pairs(bot_state.get("cleanup_before",[]),data)
    if not pairs or not cleanup_context(data,pairs[0]):return False
    pair=pairs[0]
    if not any(i.get("id")==pair["new_id"] for i in data.get("equipment",[])):
        replacement=next(i for i in data.get("inventory",[]) if i.get("id")==pair["new_id"])
        if not equipment_fits(data,replacement):return False
        equip_observed_item(win_rect,replacement)
    ensure_inventory_open(win_rect)
    current=input_context(win_rect)
    if not cleanup_context(current,pair,True):return False
    old=next(i for i in current.get("inventory",[]) if i.get("id")==pair["old_id"])
    point=old.get("point")
    if not isinstance(point,dict):return False
    def guard(latest,menu=False):
        if not cleanup_context(latest,pair,True,menu):
            raise InputBlocked("Replacement/drop context changed; retaining old gear")
        current_old=next(i for i in latest.get("inventory",[]) if i.get("id")==pair["old_id"])
        if current_old.get("slot")!=old.get("slot") or current_old.get("point")!=point:
            raise InputBlocked("Old gear slot changed; drop cancelled")
    try:
        bot_state["movement_menu_owned"]=True;bot_state["menu_owner"]="GEAR"
        win32_smooth_move_and_click(win_rect,point["x"],point["y"],button="right",input_guard=guard)
        current=wait_for_state(win_rect,lambda state:cleanup_context(state,pair,True,True),"No matching Drop option",timeout=0.65)
        drop=current["drop_menu"]
        win32_smooth_move_and_click(win_rect,drop["x"],drop["y"],input_guard=lambda state:guard(state,True))
        wait_for_state(win_rect,lambda state:not any(i.get("id")==pair["old_id"] for i in state.get("inventory",[])),
                       "Old gear removal unconfirmed",timeout=0.85)
        reason='preferred special weapon retained' if pair.get('kind')=='redundant_spec' else 'stronger same-role replacement equipped'
        print(f"[GEAR DROP OBSERVED] {old['name']}; {reason}")
        return True
    except InputBlocked as exc:
        bot_state["cleanup_failures"]=bot_state.get("cleanup_failures",0)+1
        bot_state["cleanup_retry_after"]=time.monotonic()+1
        if bot_state["cleanup_failures"]>=2:bot_state["cleanup_until"]=0
        log_limited("gear-drop",f"[GEAR KEPT] {exc}; no repeated discard loop",2)
        return False
    finally:
        dismiss_movement_menu(win_rect)


def handle_post_crate(win_rect,data):
    if damaging_fog(data):return False
    stage=bot_state.get('post_crate_stage')
    if not stage:return False
    if (data.get('phase') not in ('COMBAT','LOOTING','NAVIGATING')
            or data.get('post_kill_loot_window') is not True
            or data.get('combat_engaged') is not False
            or time.monotonic()>bot_state.get('post_crate_until',0)):
        bot_state.pop('post_crate_stage',None)
        return False
    if data.get('my_hp',99)<=45 and time.time()-bot_state.get('last_eat_time',0)>2.2:
        if heal_if_needed(win_rect):return True
    if stage=='gear':
        bot_state['last_action']='Equipping upgrades and clearing replaced gear'
        if handle_gear_cleanup(win_rect,data):return True
        if (time.monotonic()<bot_state.get('cleanup_retry_after',0)
                and bot_state.get('cleanup_failures',0)<2):return True
        weapon=choose_weapon(data)
        if weapon and not equip_loadout(win_rect,weapon,weapon_style(weapon)):return True
        bot_state['post_crate_stage']='potions'
        return True
    bot_state['last_action']='Restoring combat boosts before next opponent'
    if handle_potions(win_rect,data,post_kill=True):return True
    if post_kill_potion(data) is not None:return True  # Respect dose cooldown before finishing prep.
    bot_state.pop('post_crate_stage',None)
    bot_state['last_action']='Upgrades ready; finding next opponent'
    print('[POST-CRATE READY] Gear checked, replaced gear cleared where verified, boosts ready')
    return False


def handle_post_kill(win_rect,bridge):
    if bridge.get('combat_engaged') is True:
        return False  # Wait for a fresh combat phase; never open a crate under attack.
    if bridge.get('fog_damage_recent') is True and handle_fog_navigation(win_rect,bridge):
        bot_state['last_action']='Escaping damaging fog; key retained for crate'
        return True
    if bridge.get('awaiting_kill_key') is True and key_count(bridge)==0:
        bot_state['last_action']='Kill confirmed; waiting briefly for key inventory'
        return True
    hp=bridge.get('my_hp',99)
    can_heal=time.time()-bot_state.get('last_eat_time',0)>2.2
    if hp<=45 and can_heal and heal_if_needed(win_rect):
        return True
    if key_count(bridge)>0 and bridge.get('self_freeze_ticks',0)>0 and not damaging_fog(bridge):
        # A frozen player cannot approach an out-of-reach chest. Keep the loot
        # objective instead of repeatedly opening it or rotating to search.
        chest=choose_chest(bridge)
        if chest is None or chest.get('distance',99)>1:
            bot_state['last_action']='Kill confirmed; waiting for freeze to reach crate'
            return True
    # Use the kill key before routine boosts, old-gear cleanup, or safe-zone travel.
    searching=(CAMERA_ENABLED and bot_state.get('loot_camera_attempts',0)<6)
    crate_ready=(choose_chest(bridge) is not None or bridge.get('loot_chest_hint') or bot_state.get('pending_loot') or searching)
    if (key_count(bridge)>0 and crate_ready
            and time.monotonic()>=bot_state.get('loot_backoff_until',0)):
        handle_loot(win_rect,bridge)
        return True
    if hp<=65 and can_heal and heal_if_needed(win_rect):return True
    if handle_potions(win_rect,bridge,post_kill=True):return True
    if handle_gear_cleanup(win_rect,bridge):return True
    if not handle_fog_navigation(win_rect,bridge):handle_loot(win_rect,bridge)
    return True


def require_loot_context(data, chest, menu=False):
    if not loot_context_valid(data, chest, menu):
        raise InputBlocked("Chest/key/combat context changed; looting cancelled")


def approach_loaded_crate(win_rect,data):
    if damaging_fog(data):return False
    hint=data.get('loot_chest_hint')
    if (data.get('crate_navigation_version')!=1 or data.get('phase')!='LOOTING'
            or data.get('combat_engaged') is not False or data.get('self_freeze_ticks',0)>0
            or key_count(data)<=0 or not isinstance(hint,dict) or hint.get('id')!=29069
            or not 3<hint.get('distance',99)<=18):return False
    key=tuple(hint.get(k) for k in ('scene_x','scene_y','world_x','world_y','plane'))
    now=time.monotonic();pending=bot_state.get('crate_approach')
    if not pending or pending['key']!=key:
        pending=dict(key=key,distance=hint['distance'],progress_at=now,last_click=-100,attempts=0)
        bot_state['crate_approach']=pending
    if hint['distance']<pending['distance']:
        pending.update(distance=hint['distance'],progress_at=now,attempts=0)
    if now-pending['progress_at']>8 or pending['attempts']>=2:return False
    if now-pending['last_click']<pending.get('reclick_interval',3):return True
    current=input_context(win_rect)
    live=current.get('loot_chest_hint',{})
    if (current.get('phase')!='LOOTING' or current.get('combat_engaged') is not False
            or tuple(live.get(k) for k in ('scene_x','scene_y','world_x','world_y','plane'))!=key):return False
    virtual.request('crate_walk',phase='LOOTING',**{k:live[k] for k in ('scene_x','scene_y','world_x','world_y','plane')})
    pending.update(last_click=now,attempts=pending['attempts']+1,reclick_interval=routine_interval('crate_reclick'))
    bot_state['last_action']='Heading to nearby crate'
    print('[CRATE APPROACH] Key confirmed; minimap travel to loaded crate')
    return True


def handle_loot(win_rect, bridge):
    if damaging_fog(bridge):
        bot_state.pop("pending_loot",None);return
    if bridge.get("loot_version") != 2:
        raise InputBlocked("Restart runClient for LMS key/chest telemetry")
    pending = bot_state.get("pending_loot")
    if pending and time.monotonic()<pending["deadline"]:
        bot_state["last_action"] = "Waiting for chest/key update"
        return
    if time.monotonic()<bot_state.get("loot_backoff_until", 0):
        return
    if key_count(bridge)<=0:
        return
    chest = choose_chest(bridge)
    if chest is None:
        if approach_loaded_crate(win_rect,bridge):return
        if (bridge.get("combat_engaged") is False and CAMERA_ENABLED
                and bot_state.get("loot_camera_attempts",0)<6
                and time.monotonic()-bot_state.get("last_loot_camera",-100)>=1):
            ensure_inventory_open(win_rect)
            bot_state["last_loot_camera"]=time.monotonic()
            bot_state["loot_camera_attempts"]=bot_state.get("loot_camera_attempts",0)+1
            print("[LOOT SEARCH] Key held; checking view for a nearby chest")
            hold_camera_arrow(win_rect,"right",duration=0.65)
            return
        log_limited("loot-unavailable", "[LOOT WAITING] Key held; no visible LMS chest within 12 tiles. Camera/path assistance may be needed.", 5)
        return
    ensure_inventory_open(win_rect)
    current = input_context(win_rect)
    require_loot_context(current, chest)
    print(f"[LOOT] Opening LMS chest {chest['id']} at scene ({chest['scene_x']}, {chest['scene_y']})")
    before_ids = {item.get("id") for item in current.get("inventory", [])}
    if current.get('crate_open_version')==1:
        virtual.request('crate_open',phase=current['phase'],scene_x=chest['scene_x'],scene_y=chest['scene_y'])
        bot_state['pending_loot']=dict(keys=key_count(current),ids=before_ids,
            gear_before=[dict(i) for i in current.get('inventory',[])+current.get('equipment',[])],deadline=time.monotonic()+12)
        bot_state['last_action']='Opening confirmed LMS chest'
        print('[LOOT SUBMITTED] Bound chest Open action; waiting for key/inventory change')
        return
    try:
        bot_state["movement_menu_owned"] = True
        bot_state["menu_owner"] = "LOOT"
        point = chest["point"]
        win32_smooth_move_and_click(win_rect, point["x"], point["y"], button="right",
                                   input_guard=lambda data: require_loot_context(data, chest))
        current = wait_for_state(win_rect, lambda data: loot_context_valid(data, chest, True), "No matching Open option for LMS chest")
        point = current["chest_menu"]
        bot_state["pending_loot"] = dict(keys=key_count(current), ids=before_ids,
                                        gear_before=[dict(item) for item in current.get("inventory",[])+current.get("equipment",[])],
                                        deadline=time.monotonic()+12)
        win32_smooth_move_and_click(win_rect, point["x"], point["y"],
                                   input_guard=lambda data: require_loot_context(data, chest, True))
        print("[LOOT SUBMITTED] Chest Open clicked; waiting for key/inventory change")
        bot_state["last_action"] = "Chest Open submitted"
    except InputBlocked as exc:
        bot_state["pending_loot"] = None
        bot_state["loot_backoff_until"] = time.monotonic()+8
        log_limited("loot-blocked", f"[LOOT SKIPPED] {exc}")
    finally:
        try:
            dismiss_movement_menu(win_rect)
        except InputBlocked as exc:
            defer_menu_recovery(exc,"LOOT")


def hold_camera_arrow(win_rect, direction, duration=0.12, search_target=None):
    keys = {"left":0x25,"up":0x26,"right":0x27,"down":0x28}
    if direction not in keys:
        raise InputBlocked("Unsupported camera direction")
    before = input_context(win_rect)
    if before.get("camera_version") != 1 or before.get("menu_open") or before.get("ice_barrage_selected"):
        raise InputBlocked("Camera adjustment unavailable during menu/spell selection")
    if search_target is not None and (before.get("name")!=search_target or before.get("valid") is True
                                     or before.get("my_hp",99)<=45):return
    vk = keys[direction]
    virtual.request("key_down",key=vk,phase=before["phase"])
    try:
        deadline = time.monotonic()+duration
        while time.monotonic()<deadline:
            current=input_context(win_rect)
            if search_target is not None:
                if (current.get("name")!=search_target or current.get("valid") is True
                        or current.get("target_available") is False or current.get("my_hp",99)<=45):break
                if direction=="up" and current.get("camera_pitch",0)>=330:break
            time.sleep(0.02)
    finally:
        virtual.request("release")
        # No target/object click may use a projection from before this key release.
        bot_state["camera_wait_after_ms"] = time.time()*1000
    release = bot_state["camera_wait_after_ms"]
    wait_for_state(win_rect, lambda data: data.get("timestamp_ms",0)>=release,
                   "Waiting for target coordinates after camera movement", timeout=1.3)
    bot_state["camera_wait_after_ms"] = 0
    print(f"[CAMERA] Arrow {direction}; refreshed coordinates observed")


def handle_camera(win_rect, bridge):
    if not CAMERA_ENABLED or bot_state.get("pending_spec") or bridge.get("spec_enabled"):
        return False
    lost=(bridge.get("phase")=="COMBAT" and bridge.get("valid") is False
          and bridge.get("name") not in (None,"None") and bridge.get("target_available") is not False)
    now=time.monotonic()
    if not lost:
        bot_state.pop("camera_recovery_target",None)
        bot_state["camera_recovery_attempts"]=0
    else:
        if bot_state.get("camera_recovery_target")!=bridge.get("name"):
            bot_state["camera_recovery_target"]=bridge.get("name")
            bot_state["camera_recovery_attempts"]=0
        if bot_state.get("camera_recovery_attempts",0)>=12:
            log_limited("camera-lost","[CAMERA WAIT] Opponent still off-screen after bounded search; manual camera adjustment may be needed",5)
            return False
    if now-bot_state.get("last_camera_attempt",-100)<(0.2 if lost else 0.45):
        return False
    if lost and (bridge.get("widget_selected") or bridge.get("ice_barrage_selected")):
        ensure_inventory_open(win_rect)
        bridge=input_context(win_rect)
    direction=recovery_camera_direction(bridge,bot_state.get("camera_recovery_attempts",0)) if lost else camera_direction(bridge)
    if direction is None:
        return False
    bot_state["last_camera_attempt"]=now
    if lost:
        bot_state["camera_recovery_attempts"]=bot_state.get("camera_recovery_attempts",0)+1
        bot_state["last_action"]="Looking for current opponent"
        print(f"[CAMERA RECOVERY] Looking for {bridge.get('name')}; adjustment {bot_state['camera_recovery_attempts']}/12")
    try:
        if lost:
            hold_camera_arrow(win_rect,direction,duration=0.65 if direction=="up" else 1.4,search_target=bridge.get("name"))
        else:
            hold_camera_arrow(win_rect,direction,duration=0.12)
    except InputBlocked as exc:
        log_limited("camera-skipped",f"[CAMERA SKIPPED] {exc}")
    return True  # Fresh game geometry is required even after an interrupted adjustment.


def observe_session(data):
    active = data.get("in_instance") is True and data.get("phase") in ("COUNTDOWN","COMBAT","LOOTING","SEARCHING","NAVIGATING")
    if active:
        if not bot_state.get("session_active"):
            bot_state["opener_pending"] = True
            bot_state['opening_failures']=0
            bot_state.pop('opening_submission',None)
            bot_state['opening_click_submitted']=False
            bot_state["opening_gear_ready"] = False
            bot_state["opening_cast_ready"] = False
            for key in ("countdown_potions_done","countdown_protection_done","countdown_boost_done",
                        "countdown_spell_retry_after","countdown_spell_attempts"):
                bot_state.pop(key,None)
            bot_state.pop("magic_retry_after",None)
            bot_state.pop("loot_camera_attempts",None)
            bot_state.pop("cleanup_before",None)
            bot_state["cleanup_until"]=0
            for key in ("resume_normal_after","protection_candidate","boost_candidate","last_any_boost_attempt","attack_launch_until","last_attack_launch_at","spec_failure_streak","attack_failure_streak","movement_pause_until","last_spacing_move","combat_walk_pending","last_move_attack_ms"):
                bot_state.pop(key,None)
            bot_state["pending_spec"] = None
            bot_state["spec_armed_by_bot"] = False
        bot_state["session_active"] = True
        bot_state["match_seen"] = True
        bot_state["requeue_sent"] = False
        bot_state["requeue_attempts"] = 0
        bot_state["requeue_turns"] = 0
    elif data.get("in_instance") is False:
        bot_state["session_active"] = False


def require_barrier_context(data, barrier, menu=False, hover=False):
    if not barrier_context_valid(data,barrier,menu,hover):
        raise InputBlocked("Competitive barrier context changed; pass-through cancelled")
    if hover:
        observed=data.get("barrier_hover",{})
        point=barrier.get("point",{})
        if abs(observed.get("mouse_x",-100)-point.get("x",0))>2 or abs(observed.get("mouse_y",-100)-point.get("y",0))>2:
            raise InputBlocked("Competitive hover point changed before click")


def hover_competitive_barrier(win_rect,barrier):
    data = input_context(win_rect)
    require_barrier_context(data,barrier)
    point = barrier["point"]
    screen_point(data,win_rect,point['x'],point['y'])
    virtual.request('move',x=int(point['x']),y=int(point['y']),phase=data['phase'])
    started=time.time()*1000
    return wait_for_state(win_rect,lambda current:barrier_context_valid(current,barrier,hover=True)
                          and current.get("barrier_hover",{}).get("observed_ms",0)>=started+60
                          and abs(current["barrier_hover"].get("mouse_x",-100)-point["x"])<=2
                          and abs(current["barrier_hover"].get("mouse_y",-100)-point["y"])<=2,
                          "Competitive default action unavailable",timeout=0.8)


def recover_gate_view(win_rect,data):
    if not CAMERA_ENABLED or data.get("phase")!="REQUEUE" or data.get("in_instance") is not False:return False
    if bot_state.get("requeue_turns",0)>=10:
        log_limited("gate-search-limit","[REQUEUE WAITING] Camera search exhausted; move nearer the Competitive gate or adjust the view",5)
        return False
    if time.monotonic()<bot_state.get("gate_camera_after",0):return False
    ensure_inventory_open(win_rect)
    current=input_context(win_rect)
    if current.get("phase")!="REQUEUE" or current.get("in_instance") is not False:return False
    attempt=bot_state.get("requeue_turns",0)
    bot_state["requeue_turns"]=attempt+1
    bot_state["gate_camera_after"]=time.monotonic()+0.5
    bot_state["last_action"]="Looking for Competitive gate"
    print(f"[GATE CAMERA] Recovering gate view; adjustment {attempt+1}/10")
    direction=recovery_camera_direction(current,attempt)
    hold_camera_arrow(win_rect,direction,duration=0.65 if direction=="up" else 1.0)
    bot_state["requeue_camera_needed"]=False
    return True


def clear_lobby_spell_selection(win_rect,data):
    if data.get('phase')=='REQUEUE' and (data.get('widget_selected') or (data.get('ice_barrage_selected') or data.get('blood_barrage_selected'))):
        ensure_inventory_open(win_rect)
        return input_context(win_rect)
    return data


def handle_requeue(win_rect, bridge):
    if not REQUEUE_ENABLED or not bot_state.get("match_seen"):
        log_limited("requeue-disabled", "[REQUEUE WAITING] Auto-entry starts after an observed match; --requeue-now enables the first entry", 10)
        return
    if bot_state.get("requeue_sent"):
        if (bot_state.get("requeue_turns",0)<10 and entry_still_outside(bridge,bot_state,time.monotonic())):
            bot_state["requeue_sent"]=False
            bot_state["requeue_camera_needed"]=True
            bot_state["requeue_backoff_until"]=0
            print("[REQUEUE RETRY] Still on the lobby side after entry click; recovering camera before retry")
        else:
            log_limited("requeue-sent", "[REQUEUE WAITING] Pass-through already submitted for this match; no repeated crossing", 10)
            return
    if time.monotonic()<bot_state.get("requeue_backoff_until",0):
        return
    # Missing focus or stale state must not spend a re-entry attempt.
    current=input_context(win_rect)
    current=clear_lobby_spell_selection(win_rect,current)
    if bot_state.get("requeue_camera_needed"):
        if recover_gate_view(win_rect,current):return
    barrier = choose_barrier(current)
    if barrier is None:
        recover_gate_view(win_rect,current)
        return
    if not isinstance(barrier.get("point"),dict):
        recover_gate_view(win_rect,current)
        return
    if bot_state.get("requeue_attempts",0)>=3:
        log_limited("requeue-limit", "[REQUEUE WAITING] Three attempts made; manual entry needed", 10)
        return
    bot_state["requeue_backoff_until"] = time.monotonic()+routine_interval('lobby_retry')
    entry_origin=current.get("lobby_tile")
    try:
        point = barrier["point"]
        if current.get("competitive_entry_version")==1:
            # Semantic native action checks the current gate again on the client thread.
            virtual.request('requeue',phase='REQUEUE',id=barrier['id'],
                            scene_x=barrier['scene_x'],scene_y=barrier['scene_y'])
            bot_state["requeue_attempts"]=bot_state.get("requeue_attempts",0)+1
            bot_state["requeue_sent"]=True
            bot_state["requeue_submitted_at"]=time.monotonic()
            bot_state["requeue_origin"]=entry_origin
            bot_state["last_action"]="Competitive pass-through submitted"
            print("[REQUEUE SUBMITTED] Native verified Competitive Pass-Through; entry unconfirmed")
            return
        verified_default = False
        try:
            hover_competitive_barrier(win_rect,barrier)
            verified_default = True
        except InputBlocked as exc:
            if str(exc)!="Competitive default action unavailable":
                raise
        if verified_default:
            win32_smooth_move_and_click(win_rect,point["x"],point["y"],
                                       input_guard=lambda data:require_barrier_context(data,barrier,hover=True))
            bot_state["requeue_attempts"]=bot_state.get("requeue_attempts",0)+1
            print("[REQUEUE SUBMITTED] Verified default Pass-Through on Competitive barrier")
        else:
            bot_state["movement_menu_owned"] = True
            bot_state["menu_owner"] = "REQUEUE"
            win32_smooth_move_and_click(win_rect,point["x"],point["y"],button="right",
                                       input_guard=lambda data: require_barrier_context(data,barrier))
            current = wait_for_state(win_rect,lambda data: barrier_context_valid(data,barrier,True),
                                     "No matching Competitive Pass-Through menu option")
            point = current["barrier_menu"]
            win32_smooth_move_and_click(win_rect,point["x"],point["y"],
                                       input_guard=lambda data: require_barrier_context(data,barrier,True))
            bot_state["requeue_attempts"]=bot_state.get("requeue_attempts",0)+1
            print("[REQUEUE SUBMITTED] Verified menu Pass-Through on Competitive barrier")
        bot_state["requeue_sent"] = True
        bot_state["requeue_submitted_at"]=time.monotonic()
        bot_state["requeue_origin"]=entry_origin
        bot_state["last_action"] = "Competitive pass-through submitted"
    except InputBlocked as exc:
        if str(exc) in ("No matching Competitive Pass-Through menu option","Competitive barrier context changed; pass-through cancelled","Competitive hover point changed before click"):
            bot_state["requeue_camera_needed"]=True
            bot_state["requeue_backoff_until"]=time.monotonic()+0.5
        log_limited("requeue-blocked",f"[REQUEUE SKIPPED] {exc}")
        try:
            debug = read_target_bridge()
            print("[REQUEUE MENU DEBUG] "+json.dumps({"expected":barrier,"bounds":debug.get("menu_bounds"),
                  "hover":debug.get("barrier_hover"),"entries":debug.get("menu_debug")},ensure_ascii=True))
        except InputBlocked:
            pass
    finally:
        try:
            dismiss_movement_menu(win_rect)
        except InputBlocked as exc:
            defer_menu_recovery(exc,"REQUEUE")


def handle_potions(win_rect, bridge_data, preparing=False,post_kill=False,recovering=False):
    if bot_state.get('pending_potion'):return False
    if bridge_data.get("potion_version") != 1:
        log_limited("potion-version", "[POTION] Updated Java stats export required; potion use skipped", 10)
        return False
    if not tick_scheduler.potion_ready(bridge_data,bot_state,time.time()):
        return False
    plan = post_kill_potion(bridge_data) if post_kill else choose_potion(bridge_data, preparing,recovering=recovering)
    if plan is None:
        return False
    ensure_inventory_open(win_rect)
    current = input_context(win_rect)
    plan = post_kill_potion(current) if post_kill else choose_potion(current, preparing,recovering=recovering)
    if plan is None:
        return False
    item = plan["item"]
    if not isinstance(item.get("point"), dict):
        raise InputBlocked("Potion widget unavailable; refusing guessed coordinates")
    print(f"[POTION] {item['name']} in slot {item['slot']}: {plan['reason']}")
    click_control_point(win_rect, item["point"])
    record_potion_submission(current,item,'potion')
    bot_state["last_action"] = f"Potion click submitted: {item['name']}"
    return True


def read_target_bridge():
    try:
        data=read_live_state()  # GET /lms/state on the Agent Server (fallback: plugin /state)
        data['ground_loot_cleanup']=time.monotonic()<bot_state.get('ground_cleanup_until',0)
        if (RUNELITE_PID is None or data.get('process_id')==RUNELITE_PID) and -0.25<=time.time()-data.get('timestamp_ms',0)/1000<=1.5:
            observe_pending_food(data)
            observe_pending_potion(data)
        # Consumption can replace the provisional deadline and clear pending
        # flags. Publish those results atomically to this read's scheduler/LOS
        # callers, rather than returning the pre-confirmation timing for a frame.
        data['cover_food_pending']=bool(bot_state.get('pending_food'))
        data['food_ready_tick']=bot_state.get('food_ready_tick',0)
        data['food_attack_ready_tick']=bot_state.get('food_attack_ready_tick',0)
        data['potion_ready_tick']=bot_state.get('potion_ready_tick',0)
        if 'normal_attack_ready_tick' in bot_state:data['normal_attack_ready_tick']=bot_state['normal_attack_ready_tick']
        bot_state['hud_tick_timing']=tick_scheduler.display(data)
        data['food_attack_ready_ms']=int(bot_state.get('food_attack_ready_at',0)*1000)
        now=time.monotonic()
        data['enemy_mobile']=observe_opponent_motion(data,bot_state,now)
        if -0.25<=time.time()-data.get('timestamp_ms',0)/1000<=1.5:
            held_before=bool(bot_state.get('protection_observer',{}).get('hold'))
            observe_protection_switches(data,bot_state,now)
            if data.get('protection_hold_active') and not held_before:
                log_limited('protection-hold','[PROTECTION HOLD] Rapid weapon changes; holding prayer until attack evidence or stable equipment',2)
        return data
    except (OSError, ValueError) as exc:
        raise InputBlocked(f"Bridge unavailable: {exc}") from exc


def reset_after_kill(data,state,tracker):
    state.pop('opening_submission',None)
    state.pop('overlap_observation',None)
    state.pop('overlap_recovery',None)
    state.pop('food_attack_ready_tick',None)
    state.pop('food_tick_submission_base',None)
    state.pop('food_attack_anchor_tick',None)
    state.pop('food_attack_anchor_ms',None)
    state.pop('normal_attack_ready_tick',None)
    state.pop('potion_ready_tick',None)
    state.pop('food_ready_tick',None)
    state.pop('offense_retry_after',None)
    state.pop('pending_food',None)
    state.pop('pending_potion',None)
    state.pop('post_food_attack',None)
    state.pop('obstructed_attack',None)
    state.pop('overlap_exit_commit',None)
    state.pop('los_cover_plan',None)
    for key in ('tank_cycle','tank_armour_slots','tank_armour_target','tank_pending_until','damage_armour_pending_until','damage_armour_attempt','feint_cycle','recovery_feint'):state.pop(key,None)
    state.pop('ground_pickup_pending',None)
    state.pop('ground_upgrade_id',None)
    state.pop('ground_cleanup_until',None)
    state.pop('ground_loot_skips',None)
    state.pop('routine_food_attack_window',None)
    state.pop('last_brew_time',None)
    state.pop('brew_recovery_pending',None)
    state.pop('direct_protection_pending',None)
    state.pop('crate_approach',None)
    # Kill count is authoritative; read resources from the new bridge snapshot,
    # never manufacture full HP, spec, stats or items in local state.
    if tracker.pending:
        tracker.pending=None;tracker.cancelled+=1
    owned=bool(state.get('spec_armed_by_bot') or state.get('pending_spec'))
    for key in ('failed_cast_sequence','attack_retry','attack_cycle_weapon','river_camera_key','river_camera_attempts','river_camera_retry_after','magic_retry_after','river_cross_pending','river_cross_key','river_cross_attempts','river_cross_retry_after','aborted_spec_return','last_maul_setup_target','last_maul_setup_attack_ms','pending_spec','pending_loot','post_crate_stage','frozen_weapon_lock','opponent_motion',
                'fog_walk_pending','combat_walk_pending','resume_normal_after','camera_wait_after_ms',
                'loot_camera_attempts','last_move_attack_ms','protection_candidate','cleanup_before'):
        state.pop(key,None)
    state.update(last_eat_time=0,last_heal_time=0,last_potion_time=0,last_attack_time=0,food_attack_ready_at=0,
                 next_spec_after=0,spec_failure_streak=0,attack_failure_streak=0,
                 movement_pause_until=0,loot_backoff_until=0,cleanup_until=0,cleanup_retry_after=0,
                 last_protection_attempt=-100,protection_widget_retry_after=0,attack_launch_until=0,
                 spec_interrupted_by_heal=False,hud_energy=data.get('spec_energy','--'))
    state['spec_armed_by_bot']=owned and data.get('spec_enabled') is True
    state['last_action']='Kill confirmed; fresh inventory, stats and special energy'


def update_session_kills(data):
    if RUNELITE_PID is not None and data.get("process_id")!=RUNELITE_PID:return
    if not -0.25<=time.time()-data.get("timestamp_ms",0)/1000<=1.5:
        return
    bot_state["hud_process_id"]=data.get("process_id")
    bot_state["hud_points"]=data.get("lms_points")
    bot_state["hud_points_verified"]=data.get("lms_points_verified") is True
    added=session_kills.observe(data)
    bot_state["session_kills"]=session_kills.total
    if added:
        reset_after_kill(data,bot_state,attack_timing)
        fog_recovery.reset()
        print(f"[SESSION KILLS] +{added}; total={session_kills.total}")
        print(f"[KILL RESET] Previous fight waits cleared; live HP={data.get('my_hp')}; special={data.get('spec_energy')}%; inventory read fresh")


def observe_combat_takeover(data,state):
    previous=state.get('last_control_phase')
    phase=data.get('phase');state['last_control_phase']=phase
    # Gas escape is allowed during combat. Its own pending walk must not look
    # like a new attacker taking over travel on every controller frame.
    interrupted_travel=bool(state.get('fog_walk_pending')) and not damaging_fog(data)
    if phase=='COMBAT' and data.get('combat_engaged') is True and (previous in ('NAVIGATING','LOOTING','SEARCHING') or interrupted_travel):
        for key in ('pending_loot','crate_approach','post_crate_stage'):
            state.pop(key,None)
        for key in ('fog_walk_pending','post_crate_stage','combat_walk_pending','camera_wait_after_ms'):
            state.pop(key,None)
        state['hud_blocked_at']=-100
        state['last_action']='Attacker detected; combat takes priority'
        return True
    return False


def poll_paused_reporting():
    data=read_target_bridge()
    age=time.time()-data.get('timestamp_ms',0)/1000
    if not -0.25<=age<=1.5:return
    update_session_kills(data)
    if fight_report.active:
        saved=fight_report.observe(data,attack_timing)
        if saved:print(f"[MATCH REPORT] Saved while paused: {saved}",flush=True)
        fight_report.checkpoint(attack_timing)


def main():
    from agent_bridge import ensure_running
    try:ensure_running()
    except OSError as exc:print(f"[AGENT MONITOR] Start deferred: {type(exc).__name__}")
    global LIVE_INPUT, EXPECTED_PHASE, MOVEMENT_ENABLED, CAMERA_ENABLED, REQUEUE_ENABLED,controller_lease,RUNELITE_PID,LOS_ENABLED
    parser = argparse.ArgumentParser(description="Microbot virtual-input LMS controller")
    parser.add_argument("--live", action="store_true", help="Enable scripted input; default only reports diagnostics")
    parser.add_argument("--runelite-pid",type=int,help="Bind automatic startup to its RuneLite process")
    parser.add_argument("--diagnose-once", action="store_true", help="Print bridge/window mapping and exit without input")
    parser.add_argument("--check-bridge", action="store_true", help="Check Java/Python versions without combat or input")
    parser.add_argument("--movement", action="store_true", help="Accepted for compatibility; movement is restricted to frozen-opponent cover")
    parser.add_argument("--no-camera", action="store_true", help="Disable visibility-oriented arrow-key camera adjustments")
    parser.add_argument('--no-los',action='store_true',help='Disable experimental cover; use copied Tick-Test combat')
    parser.add_argument("--no-requeue", action="store_true", help="Disable Competitive barrier entry after matches")
    parser.add_argument("--requeue-now", action="store_true", help="Also allow initial Competitive entry before an observed match")
    args = parser.parse_args()
    CAMERA_ENABLED = not args.no_camera
    LOS_ENABLED=not args.no_los
    REQUEUE_ENABLED = not args.no_requeue
    bot_state["match_seen"] = args.requeue_now
    MOVEMENT_ENABLED = True  # Native-validated recovery positioning and frozen cover.
    if args.check_bridge:
        data = read_target_bridge()
        print(f"los_cover_version={data.get('los_cover_version')}; expected=3")
        if data.get('los_cover_version')!=3:raise InputBlocked('Restart Microbot with Scoots LMS enabled')
        print(f"schema_version={data.get('schema_version')}; control_version={data.get('control_version')}; expected=2")
        age = time.time() - data.get("timestamp_ms", 0) / 1000
        print(f"Bridge age={age:.2f}s; phase={data.get('phase')}; process_id={data.get('process_id')}")
        if data.get("control_version") != 2:
            raise InputBlocked("Old plugin data: stop runClient, restart it, and fully log in")
        if not -0.25 <= age <= 1.5:
            raise InputBlocked("Bridge is stale; wait until the restarted RuneLite is logged in")
        if data.get("microbot_input_version")!=1:
            raise InputBlocked("Enable LMS Companion (Microbot) in Microbot first")
        print(f"potion_version={data.get('potion_version')}; expected=1")
        print(f"companion_version={data.get('companion_version')}; expected=3")
        if data.get("companion_version") != 3:
            raise InputBlocked("Restart runClient for total LMS points in the chatbox companion")
        if data.get("potion_version") != 1:
            raise InputBlocked("Restart runClient to load the new potion stats export")
        print(f"combat_version={data.get('combat_version')}; expected=1")
        if data.get("combat_version") != 1:
            raise InputBlocked("Restart runClient to load gear and special-attack telemetry")
        if args.movement:
            print(f"movement_version={data.get('movement_version')}; expected=3")
            if data.get("movement_version") != 3:
                raise InputBlocked("Restart runClient for movement telemetry")
        print(f"loot_version={data.get('loot_version')}; expected=2")
        if data.get("loot_version") != 2:
            raise InputBlocked("Restart runClient for key/chest telemetry")
        print(f"travel_version={data.get('travel_version')}; expected=2")
        print(f"camera_version={data.get('camera_version')}; expected=1")
        if data.get("travel_version") != 2 or data.get("camera_version") != 1:
            raise InputBlocked("Restart runClient for barrier/camera telemetry")
        print(f"switch_version={data.get('switch_version')}; expected=1")
        if data.get("switch_version") != 1:
            raise InputBlocked("Restart runClient for fast equipment/tab/spec observations")
        print(f"offense_version={data.get('offense_version')}; expected=2")
        if data.get("offense_version") != 2:
            raise InputBlocked("Restart runClient for offensive prayer observations")
        print(f"protection_version={data.get('protection_version')}; expected=4")
        if data.get("protection_version") != 4:
            raise InputBlocked("Restart runClient for distance-aware verified protection prayers")
        print(f"fog_version={data.get('fog_version')}; expected=8; LMS active={data.get('lms_match_active')}; marker={data.get('fog_destination')}; distance={data.get('fog_distance')}")
        if data.get("fog_version") != 8:
            raise InputBlocked("Restart runClient for LMS fog destination and routing")
        print(f"freeze_version={data.get('freeze_version')}; expected=1")
        if data.get("freeze_version") != 1:
            raise InputBlocked("Restart runClient for fast self-freeze observations")
        print(f"targeting_version={data.get('targeting_version')}; expected=1")
        if data.get("targeting_version") != 1:
            raise InputBlocked("Restart runClient for available-opponent selection")
        print(f"reentry_version={data.get('reentry_version')}; expected=1")
        if data.get("reentry_version") != 1:
            raise InputBlocked("Restart runClient for manual-exit re-entry detection")
        print(f"camera_recovery_version={data.get('camera_recovery_version')}; expected=1")
        if data.get("camera_recovery_version") != 1:
            raise InputBlocked("Restart runClient for off-screen opponent recovery")
        print(f"attack_diagnostics_version={data.get('attack_diagnostics_version')}; expected=1")
        if data.get("attack_diagnostics_version") != 1:
            raise InputBlocked("Restart runClient for raw animation diagnostics")
        print(f"kills_version={data.get('kills_version')}; expected=1")
        if data.get("kills_version") != 1:
            raise InputBlocked("Restart runClient for session kill counting")
        print(f"combat_feedback_version={data.get('combat_feedback_version')}; expected=1")
        if data.get('combat_feedback_version')!=1:raise InputBlocked('Restart Microbot for server combat feedback')
        print(f"recovery_gear_version={data.get('recovery_gear_version')}; expected=1")
        if data.get('recovery_gear_version')!=1:raise InputBlocked('Restart Microbot for confirmed post-cast recovery gear')
        print(f"inventory_room_version={data.get('inventory_room_version')}; expected=1")
        if data.get('inventory_room_version')!=1:raise InputBlocked('Restart Microbot for safe inventory cleanup')
        print(f"ground_loot_version={data.get('ground_loot_version')}; expected=1")
        if data.get('ground_loot_version')!=1:raise InputBlocked('Restart Microbot for ground equipment upgrades')
        print(f"cleanup_version={data.get('cleanup_version')}; expected=1")
        if data.get("cleanup_version") != 1:
            raise InputBlocked("Restart runClient for verified old-gear dropping")
        print("VERSION CHECK PASSED. No input issued; spell casting still requires a live test.")
        return
    LIVE_INPUT = args.live and not args.diagnose_once
    print("Controller: SCRIPTED. Frozen model is unchanged and is NOT driving these decisions.")
    print('Tick combat engine: 1. One committed normal attack plan; prepare in recovery, queue on final tick.')
    print(f'Line-of-sight experiment: {LOS_ENABLED}. Nearby cover search with short reversible routes; freeze is estimated.')
    print("Movement: frozen-opponent cover only. No lateral combat ground clicks.")
    print("Microbot virtual input. F8 inside Microbot toggles pause. Desktop pointer stays free.")
    if args.diagnose_once:
        data = read_target_bridge()
        print(json.dumps(data, indent=2))
        validate_bridge(data)
        win = get_runelite_window()
        print("WINDOW:", win)
        if data.get("valid"):
            print("TARGET SCREEN:", screen_point(data, win, data.get("x"), data.get("y"), True))
        print("No mouse or keyboard input was issued.")
        return
    controller_lease=ControllerGroupLease()
    if not controller_lease.acquired:
        print("Controller already running; duplicate startup skipped.")
        return
    RUNELITE_PID=args.runelite_pid
    print("Controller ready and paused. Press F8 inside Microbot.",flush=True)
    Thread(target=global_listener_thread, daemon=True).start()
    Thread(target=run_hud_overlay, daemon=True).start()
    prep_stage = 0
    previous_phase = None
    while True:
        try:
            if RUNELITE_PID is not None and not process_alive(RUNELITE_PID):
                print("RuneLite closed; stopping controller.",flush=True)
                return
            if pause_control.resume_at_boundary(LIVE_INPUT):
                clear_interrupted_actions(bot_state,attack_timing)
                print(f"[RESUMED] {bot_state['status_text']}; checking fresh game state before input",flush=True)
            if bot_state["paused"]:
                fight_report.set_activity("Paused")
                if time.monotonic()-bot_state.get("last_kill_poll",-100)>=0.5:
                    bot_state["last_kill_poll"]=time.monotonic()
                    try:
                        poll_paused_reporting()
                    except InputBlocked:
                        pass
                time.sleep(0.03)
                continue
            fight_report.set_activity("Heading to safety" if bot_state.get("fog_walk_pending") else
                                      "Awaiting attack" if attack_timing.pending or bot_state.get("pending_spec") else "Between actions")
            raw_bridge = read_target_bridge()
            update_session_kills(raw_bridge)
            feedback=raw_bridge.get('combat_feedback')
            if feedback:
                marker=(feedback.get('tick'),feedback.get('target'),feedback.get('message'))
                if marker!=bot_state.get('last_combat_feedback'):
                    bot_state['last_combat_feedback']=marker
                    print('[COMBAT FEEDBACK] '+json.dumps(feedback))
            age=time.time()-raw_bridge.get("timestamp_ms",0)/1000
            if -0.25<=age<=1.5:
                if reset_requeue_after_resume(raw_bridge,bot_state):
                    print("[REQUEUE RESET] Back on entry side after manual pause; entry available again")
                try:
                    saved=fight_report.observe(raw_bridge,attack_timing)
                    if saved: print(f"[MATCH REPORT] Saved: {saved}")
                    live=fight_report.checkpoint(attack_timing)
                    if live:log_limited('live-report',f"[LIVE REPORT] {live}",15)
                except OSError as exc:
                    log_limited("report-save",f"[REPORT] Could not save match report: {exc}",5)
                bot_state.update(hud_observed_at=time.monotonic(),hud_opponent_name=raw_bridge.get("name"),
                                 hud_enemy_health_ratio=raw_bridge.get("enemy_health_ratio"),
                                 hud_enemy_health_scale=raw_bridge.get("enemy_health_scale"),
                                 hud_energy=raw_bridge.get("spec_energy","--"),hud_frozen=raw_bridge.get("self_freeze_ticks",0)>0,
                                 hud_food=sum(i.get("quantity",0) for i in raw_bridge.get("inventory",[]) if str(i.get("name","")).lower() in FOOD_NAMES),
                                 hud_report=fight_report.latest,hud_overlay_upgrades=ground_loot.upgrade_labels(raw_bridge))

            if raw_bridge.get("control_version") != 2:
                raise InputBlocked("Java plugin is still the old build: STOP runClient in IntelliJ, then run it again and log in")
            if LOS_ENABLED and raw_bridge.get('los_cover_version')!=3:
                raise InputBlocked('Restart Microbot with the updated Scoots LMS plugin for nearby cover routes')
            if raw_bridge.get('combat_feedback_version')!=1:
                raise InputBlocked('Restart Microbot with the updated Scoots LMS plugin for combat feedback')
            if raw_bridge.get('recovery_gear_version')!=1:
                raise InputBlocked('Restart Microbot with the updated Scoots LMS plugin for tank/feint recovery')
            if raw_bridge.get('inventory_room_version')!=1:
                raise InputBlocked('Restart Microbot with the updated Scoots LMS plugin for safe inventory cleanup')
            if raw_bridge.get('ground_loot_version')!=1:
                raise InputBlocked('Restart Microbot with the updated Scoots LMS plugin for ground upgrades')
            observe_loot(raw_bridge)
            if -0.25<=time.time()-raw_bridge.get("timestamp_ms",0)/1000<=1.5:
                observe_session(raw_bridge)
            bridge = validate_bridge(raw_bridge)
            if observe_combat_takeover(bridge,bot_state):
                fog_recovery.reset()
                print('[COMBAT TAKEOVER] Attacker detected; cleared safety travel and preparation waits')
            if bridge.get("timestamp_ms",0)<bot_state.get("camera_wait_after_ms",0):
                log_limited("camera-refresh", "[CAMERA WAITING] Holding clicks until coordinates refresh")
                time.sleep(0.05)
                continue
            bot_state["camera_wait_after_ms"] = 0
            phase = bridge["phase"]
            swap_timing.observe(bridge)
            observe_queued_overlap_attack(bridge)
            outcome = attack_timing.observe(bridge,time.time())
            if outcome:
                bot_state.pop('attack_cycle_weapon',None)
                detail=attack_timing.last_diagnostic if outcome in ("unconfirmed","cancelled") else None
                if detail:
                    fight_report.record_attack_detail(detail)
                    snapshot=detail["end"]
                    print("[ATTACK DETAIL] "+json.dumps(dict(reason=detail["reason"],start_weapon=detail["start"].get("weapon_name"),
                          end_weapon=snapshot.get("weapon_name"),distance=snapshot.get("enemy_distance"),
                          frozen=snapshot.get("self_freeze_ticks"),interaction=snapshot.get("interacting_name"),
                          animation=snapshot.get("last_animation_id"),animation_target=snapshot.get("last_animation_target"),
                          waited_ms=detail["waited_ms"],budget_ms=detail["budget_ms"]),ensure_ascii=True))
                print(f"[ATTACK {outcome.upper()}] submitted={attack_timing.submitted}; animation-observed={attack_timing.observed}; unconfirmed={attack_timing.unconfirmed}; cancelled={attack_timing.cancelled}; damage unconfirmed")
                if outcome == "unconfirmed":
                    tick_combat_event('UNCONFIRMED',bridge,'confirmation deadline expired; next cycle may choose a new attack')
                    tick_combat_plan.reset()
                    bot_state["last_attack_time"] = 0
                    bot_state["attack_failure_streak"]=bot_state.get("attack_failure_streak",0)+1
                    if bot_state['attack_failure_streak']<=2 and detail:
                        bot_state['attack_retry']=dict(target=detail['target'],weapon=detail['end'].get('weapon_name',''),
                            baseline=detail['end'].get('attack_animation_ms',0),until=time.monotonic()+2)
                    if detail and combat_recovery.failed_cast_fallback(detail,bridge,bot_state,time.monotonic()):
                        print('[CAST RECOVERY] Two unconfirmed casts; usable range/melee preferred for six seconds')
                    if detail and observe_overlap_failure(detail,bot_state):
                        print('[OVERLAP RECOVERY] Same-tile attack failed; keep weapon and queue opponent clicks instead of restarting setup')
                    if bot_state["attack_failure_streak"]>=2:
                        bot_state["movement_pause_until"]=time.monotonic()+8
                        print("[ATTACK PRIORITY] Optional movement held while attack attempts recover")
                elif outcome == "observed":
                    bot_state.pop("failed_cast_sequence",None)
                    if bridge.get('tick_scheduler_version')==1:
                        tick_combat_event('OBSERVED',bridge,'native attack animation confirmed; damage unconfirmed')
                    opening=bot_state.get('opening_submission')
                    if opening and bridge.get('attack_animation_target')==opening['target'] and bridge.get('attack_animation_ms',0)>opening['baseline']:
                        bot_state['opener_pending']=False
                        bot_state.pop('opening_submission',None)
                        print('[OPENING OBSERVED] Opening attack animation confirmed; normal combat enabled')
                    clear_food_recovery_after_attack(bridge,bot_state)
                    bot_state.pop('normal_attack_ready_tick',None)
                    bot_state["attack_failure_streak"]=0
                    bot_state.pop('attack_retry',None)
                elif outcome == 'cancelled':
                    tick_combat_event('CANCELLED',bridge,detail.get('reason','attack wait cancelled') if detail else 'attack wait cancelled')
                    tick_combat_plan.reset()
                    bot_state.pop('attack_retry',None)

            EXPECTED_PHASE = phase
            if phase != previous_phase:
                if bot_state.get('los_cover_plan'):print(f'[LOS RELEASE] Phase changed {previous_phase} -> {phase}; target={bridge.get("name")}')
                bot_state.pop('los_cover_plan',None)
                tick_combat_plan.reset()
                prep_stage = 0
                bot_state["engaged_target"] = "None"
                previous_phase = phase
            bot_state.update(phase=phase, target_found=bridge.get("valid") is True,
                             target_name=bridge.get("name", "None"), enemy_style=bridge.get("enemy_style", "NONE"),
                             enemy_prayer=bridge.get("enemy_prayer", "NONE"), active_protection_prayer=bridge.get("my_prayer", "NONE"))
            if bot_state["paused"]:
                time.sleep(0.05)
                continue
            win = get_runelite_window()
            bot_state["tick"] += 1
            log_limited("window", f"[WINDOW] {win} | target=({bridge.get('x')}, {bridge.get('y')})", 5)
            if LIVE_INPUT and bot_state.get("movement_menu_owned"):
                dismiss_movement_menu(win)
            if not LIVE_INPUT:
                bot_state["last_action"] = f"{phase}: diagnostic; no input"
                log_limited("diagnostic", f"[DIAGNOSTIC] Phase={phase}. No input. Start with --live to enable scripted controls.", 5)
            elif handle_damaging_fog(win,bridge):
                time.sleep(0.03)
            elif handle_post_crate(win,bridge):
                time.sleep(0.03)
            elif handle_ground_loot(win,bridge):
                time.sleep(0.03)
            elif phase == "COUNTDOWN":
                prepare_countdown_cast(win,bridge)
            elif phase == "REQUEUE":
                fog_recovery.reset()
                bot_state.pop("fog_need_camera",None)
                handle_requeue(win,bridge)
            elif phase == "NAVIGATING":
                if bridge.get("my_hp",99)<=65 and time.time()-bot_state.get("last_eat_time",0)>2.2 and heal_if_needed(win):
                    continue
                if handle_gear_cleanup(win,bridge):
                    continue
                handle_fog_navigation(win,bridge)
            elif phase == "LOOTING":
                handle_post_kill(win,bridge)
            else:
                if phase=='COMBAT':log_limited('los-state',f"[LOS STATE] self_freeze={bridge.get('self_freeze_ticks')}; enemy_freeze={bridge.get('enemy_freeze_estimated_ticks')}; pairs={len(bridge.get('los_cover_pairs',[]))}; {bridge.get('los_cover_status','cover status unavailable')}",3)
                if handle_instant_followup(win,bridge):
                    time.sleep(0.03)
                    continue
                if handle_frozen_obstruction(win,bridge):
                    release_normal_plan_for_queue()
                    time.sleep(0.03)
                    continue
                if bridge.get('tick_scheduler_version')!=1 and recover_aborted_special(win,bridge):
                    time.sleep(0.03)
                    continue
                if handle_frozen_overlap(win,bridge):
                    release_normal_plan_for_queue()
                    time.sleep(0.03)
                    continue
                if handle_los_cover(win,bridge,allow_start=True):
                    time.sleep(0.03)
                    continue
                if handle_recovery_gear(win,bridge):
                    time.sleep(0.03)
                    continue
                if handle_brew_recovery(win,bridge):
                    time.sleep(0.03)
                    continue
                if run_tick_combat(win,bridge):
                    time.sleep(0.03)
                    continue
                if prepare_attack_after_food(win,bridge):
                    time.sleep(0.03)
                    continue
                if not handle_smart_combat_overrides(win, bridge):
                    if retry_unconfirmed_attack(win,bridge):
                        time.sleep(0.03)
                        continue
                    if handle_gear_cleanup(win,bridge):
                        continue
                    if bridge.get("valid") is True:
                        bot_state.pop("camera_recovery_target",None)
                        bot_state["camera_recovery_attempts"]=0
                    elif bridge.get("name") not in (None,"None") and bridge.get("target_available") is not False:
                        if handle_camera(win,bridge):
                            time.sleep(0.03)
                            continue
                    if handle_fog_navigation(win,bridge):
                        time.sleep(0.03)
                        continue
                    if process_pending_spec(win):
                        time.sleep(0.03)
                        continue
                    if bridge.get('enemy_freeze_estimated_ticks',0)>=5 and handle_movement(win):
                        time.sleep(0.03)
                        continue
                    if attack_timing.pending:
                        bot_state["last_action"] = "Waiting briefly for submitted attack animation"
                        time.sleep(0.03)
                        continue
                    attack_due = attack_timing.due(bridge,time.time(),bot_state.get("last_eat_time",0))
                    if bridge.get('tick_scheduler_version')==1 and bot_state.get('last_plan_tick')!=bridge.get('game_tick'):
                        bot_state['last_plan_tick']=bridge.get('game_tick')
                        print(f"[TICK PLAN] tick={bridge.get('game_tick')} ready={attack_due} {tick_scheduler.display(bridge)} weapon={bridge.get('weapon_name')} target={bridge.get('name')}")
                    if (bot_state.get("resume_normal_after") is not None and time.monotonic()>=bot_state["resume_normal_after"]
                            and time.time()-bot_state.get("last_eat_time",0)>=1.8):
                        attack_due=(tick_scheduler.remaining_ticks(bridge)==0 if bridge.get('tick_scheduler_version')==1 else True)
                    if not attack_due and not bot_state.get("opener_pending") and special_candidate(bridge,instant_only=True):
                        if attempt_special(win,bridge,instant_only=True):
                            continue
                    if attack_due and handle_opening_attack(win,bridge):
                        if bot_state.get('opening_click_submitted'):
                            attack_timing.submit(bot_state.get('opening_submission',{}).get('data',bridge),time.time(),bot_state.get("last_eat_time",0))
                        time.sleep(0.03)
                        continue
                    # Take a ready special opportunity before optional camera or spacing moves.
                    if not bot_state.get("opener_pending") and bridge.get("valid") is True and attack_due:
                        if attempt_special(win,bridge):
                            time.sleep(0.03)
                            continue
                    if not attack_due and attempt_special(win,bridge,preparing=True):
                        continue
                    if not attack_due and prepare_spell_for_next_tick(win,bridge):
                        continue
                    if not attack_due and prepare_next_weapon(win,bridge):
                        continue
                    if not attack_due and reconcile_combat_armour(win,bridge):
                        continue
                    if not attack_due:
                        boost_style=weapon_style(dict(name=bridge.get("weapon_name","")))
                        if (boost_style in ("MAGIC","RANGED","MELEE") and missing_boosts(bridge,boost_style)
                                and ensure_offensive_prayers(win,boost_style)):
                            time.sleep(0.03)
                            continue
                    if not attack_due and handle_camera(win,bridge):
                        time.sleep(0.05)
                        continue
                    now = time.time()
                    if bridge.get("valid") is True and attack_due:
                        if prepare_combat_attack(win):
                            time.sleep(0.05)
                            continue
                        prepare_magic_attack(win)
                        current = input_context(win)
                        check_same_opponent(current,bridge.get("name"))
                        if human_click_canvas(win, current.get("x"), current.get("y")):
                            bot_state.pop("resume_normal_after",None)
                            attack_timing.submit(current,time.time(),bot_state.get("last_eat_time",0))
                            bot_state["attack_from_under"] = False
                            bot_state["engaged_target"] = bridge["name"]
                            bot_state["last_attack_time"] = time.time()
                            bot_state["last_action"] = f"Attack click submitted: {bridge['name']}"
                if bridge.get("interacting_name") == bridge.get("name") and bridge.get("name") not in (None, "None"):
                    log_limited("interaction", f"[GAME STATE] Local player interacting with {bridge['name']}; not proof of damage", 3)
            time.sleep(0.05)
        except (InputBlocked, KeyError, TypeError, ValueError, OverflowError) as exc:
            if isinstance(locals().get('bridge'),dict) and bridge.get('tick_scheduler_version')==1:
                tick_combat_event('INTERRUPTED',bridge,str(exc))
            bot_state["target_found"] = False
            bot_state["last_action"] = str(exc)
            notice="Waiting for the game"
            text=str(exc).lower()
            if "protection prioritized" in text: notice="Protection updated; resuming attack"
            elif "equipment change unconfirmed" in text: notice="Checking weapon switch"
            elif "special" in text: notice="Recovering special attack controls"
            elif "manual input" in text: notice="Yielding to your mouse input"
            elif "frozen" in text: notice="Frozen; switching style or waiting for reach"
            elif "focus" in text: notice="Focus RuneLite to continue"
            elif "bridge" in text or "stale" in text: notice="Waiting for fresh game data"
            elif "phase" in text: notice="Match is changing; waiting"
            elif "window" in text or "resized" in text: notice="Waiting for the game window"
            bot_state.update(hud_blocked_at=time.monotonic(),hud_notice=notice)
            log_limited("blocked", f"[INPUT BLOCKED] {exc}")
            time.sleep(0.1)


def install_activity_tracking():
    actions={"human_click_canvas":("Attacking",None),"prepare_next_weapon":("Changing gear",None),"equip_loadout":("Changing gear",None),"equip_observed_item":("Changing gear",None),
             "ensure_offensive_prayers":("Setting prayers",None),"ensure_protection_prayer":("Setting prayers",None),
             "prepare_magic_attack":("Selecting spell",None),"eat_food":("Eating",None),
             "handle_potions":("Drinking potion",None),"handle_brew":("Drinking healing brew",None),"handle_movement":("Repositioning",None),
             "handle_fog_navigation":("Heading to safety",None),"handle_loot":("Opening chest",None),"handle_gear_cleanup":("Clearing old gear","Gear discarded"),
             "handle_camera":("Adjusting view",None),"attempt_special":("Preparing special",None)}
    for name,(category,count) in actions.items():
        globals()[name]=instrument(globals()[name],fight_report,bot_state,category,count)


if __name__ == "__main__":
    console_mode=configure_console_selection()
    install_activity_tracking()
    try:
        main()
    except (InputBlocked, KeyboardInterrupt) as exc:
        print(f"Stopped: {exc}")
    finally:
        try:
            saved=fight_report.finish(attack_timing,"Controller stopped; partial report")
            if saved: print(f"[MATCH REPORT] Saved: {saved}")
        except OSError as exc:
            print(f"[REPORT] Could not save report: {exc}")
        if console_mode:
            kernel,handle,original_mode=console_mode
            kernel.SetConsoleMode(handle,original_mode)

        if controller_lease is not None:controller_lease.close()
