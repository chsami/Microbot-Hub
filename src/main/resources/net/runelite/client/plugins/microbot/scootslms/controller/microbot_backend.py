"""Authenticated adapter for Microbot virtual input. No physical cursor APIs.

Commands go to POST /lms/input on Microbot's Agent Server, or to the plugin's own
loopback /input route when the Agent Server is off (see client_api.py).
"""
from bridge_contract import InputBlocked
from client_api import ClientUnavailable, CommandRejected, default_client


def request(op, **fields):
    try:
        return default_client().command(op, **fields)
    except CommandRejected as rejected:
        raise InputBlocked(str(rejected)) from rejected
    except ClientUnavailable as error:
        raise InputBlocked(f'Microbot plugin connection unavailable ({error})') from error
