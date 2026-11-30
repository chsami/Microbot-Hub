"""F8 pauses immediately; only the main loop can commit a queued resume."""
from threading import Lock


class PauseControl:
    def __init__(self,state):
        self.state=state
        self.lock=Lock()
        self.was_down=False
        self.last_edge=-100.0
        self.resume_requested=False

    def key_event(self,down,now):
        with self.lock:
            rising=down and not self.was_down
            self.was_down=down
            if not rising or now-self.last_edge<0.2: return None
            self.last_edge=now
            if self.resume_requested:
                self.resume_requested=False
                self.state['status_text']='PAUSED (Mouse Free)'
            elif self.state['paused']:
                self.resume_requested=True
                self.state['status_text']='PAUSED (Resume requested)'
            else:
                self.state['paused']=True
                self.state['status_text']='PAUSED (Mouse Free)'
            return self.state['status_text']

    def resume_at_boundary(self,live):
        with self.lock:
            if not self.resume_requested: return False
            self.resume_requested=False
            self.state['paused']=False
            self.state['status_text']='ACTIVE (Scripted)' if live else 'DIAGNOSTIC (No Input)'
            return True


def clear_interrupted_actions(state,tracker):
    if tracker.pending:
        tracker.pending=None
        tracker.cancelled+=1
    state['pending_spec']=None
    state.pop('fog_walk_pending',None)
    state.pop('combat_walk_pending',None)
    state.pop('los_cover_plan',None)
    state.pop('last_move_attack_ms',None)
    state['last_attack_time']=0
    state['engaged_target']='None'
    state['camera_wait_after_ms']=0
    state['attack_from_under']=False
    state.pop('resume_normal_after',None)
    state.pop('attack_launch_until',None)
    state.pop('last_attack_launch_at',None)
    state.pop('protection_candidate',None)
    state.pop('boost_candidate',None)
    state['resume_requeue_check']=True
    # Keep menu ownership and special-toggle ownership for verified cleanup.


def pause_status_identity(status):
    # Native F8 state and the core client's pause are separate controls. A user
    # changing either must be observed, even if the native F8 epoch is unchanged.
    return (status['epoch'], bool(status.get('global_paused',False)))
