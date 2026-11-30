"""Accumulate observed per-match LMS kill increases for one Python session."""
class SessionKills:
    def __init__(self):
        self.total=0
        self.last=0
        self.initialized=False
        self.active=False

    def observe(self,data):
        if data.get('kills_version')!=1: return 0
        count=data.get('match_kills')
        if type(count) is not int or not 0<=count<=23: return 0
        if data.get('in_instance') is False:
            self.active=False
            self.last=0
            self.initialized=True
            return 0
        if data.get('lms_match_active') is not True or data.get('in_instance') is not True:
            return 0
        if not self.initialized:
            # Starting midway through a match must not credit earlier kills.
            self.last=count
            self.active=True
            self.initialized=True
            return 0
        if not self.active:
            self.last=0
            self.active=True
        added=count-self.last if count>=self.last else count
        self.last=count
        self.total+=added
        return added
