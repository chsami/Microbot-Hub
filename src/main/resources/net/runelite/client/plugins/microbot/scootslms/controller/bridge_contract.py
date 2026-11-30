"""Pure validation shared by the live controller and offline checks."""
import math
import time


class InputBlocked(RuntimeError):
    pass


def number(data, key):
    value = data[key]
    if isinstance(value, bool) or not isinstance(value, (int, float)) or not math.isfinite(value):
        raise InputBlocked(f"Invalid numeric field: {key}")
    return value


def validate_bridge(data, now=None):
    if not isinstance(data, dict) or data.get("schema_version") != 2:
        raise InputBlocked("Restart RuneLite with the updated Java plugin (bridge schema 2 required)")
    age = (time.time() if now is None else now) - number(data, "timestamp_ms") / 1000
    if not -0.25 <= age <= 1.5:
        raise InputBlocked(f"Bridge stale or clock invalid (age {age:.2f}s)")
    if data.get("phase") not in ("COUNTDOWN", "COMBAT", "LOOTING", "REQUEUE", "NAVIGATING", "SEARCHING"):
        raise InputBlocked("Waiting for countdown or combat")
    if data.get("input_backend")!="microbot_virtual":
        raise InputBlocked("Microbot virtual input bridge required")
    if data.get("geometry_valid") is not True:
        raise InputBlocked("Game canvas geometry unavailable")
    for key in ("canvas_width", "canvas_height", "display_width", "display_height", "awt_client_width", "awt_client_height", "process_id"):
        if number(data, key) <= 0:
            raise InputBlocked(f"Invalid {key}")
    if number(data, "canvas_offset_x") < 0 or number(data, "canvas_offset_y") < 0:
        raise InputBlocked("Negative canvas offset")
    if data["canvas_offset_x"] + data["display_width"] > data["awt_client_width"] or data["canvas_offset_y"] + data["display_height"] > data["awt_client_height"]:
        raise InputBlocked("Canvas outside RuneLite client")
    return data


def screen_point(data, window, x, y, attack=False):
    for value in (x, y):
        if isinstance(value, bool) or not isinstance(value, (int, float)) or not math.isfinite(value):
            raise InputBlocked("Non-finite canvas coordinate")
    if not (0 <= x < data["canvas_width"] and 0 <= y < data["canvas_height"]):
        raise InputBlocked("Coordinate outside canvas")
    if attack:
        if data.get("valid") is not True:
            raise InputBlocked("No valid opponent point")
        vx, vy = number(data, "viewport_x"), number(data, "viewport_y")
        vw, vh = number(data, "viewport_width"), number(data, "viewport_height")
        if not (vx + 4 <= x < vx + vw - 4 and vy + 4 <= y < vy + vh - 4):
            raise InputBlocked("Opponent point outside game viewport")
    return int(x),int(y)
