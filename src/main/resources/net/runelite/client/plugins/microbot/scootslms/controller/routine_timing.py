"""Small timing variation for routine retries; never used for combat gates."""
from random import uniform

def routine_interval(action):
    low, high = {
        'lobby_retry': (8.0, 8.4),
        'crate_reclick': (3.0, 3.25),
    }[action]
    return uniform(low, high)
