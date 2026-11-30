"""Read the bridge without preventing Java's atomic replacement on Windows."""
import ctypes
from ctypes import wintypes
import json
import os
import time


def open_shared_read(path):
    if os.name != 'nt':
        return open(path, 'r', encoding='utf-8')
    import msvcrt
    kernel = ctypes.WinDLL('kernel32', use_last_error=True)
    create = kernel.CreateFileW
    create.argtypes = [wintypes.LPCWSTR, wintypes.DWORD, wintypes.DWORD, wintypes.LPVOID,
                       wintypes.DWORD, wintypes.DWORD, wintypes.HANDLE]
    create.restype = wintypes.HANDLE
    kernel.CloseHandle.argtypes = [wintypes.HANDLE]
    handle = create(str(path), 0x80000000, 0x7, None, 3, 0x80, None)
    if handle == ctypes.c_void_p(-1).value:
        raise ctypes.WinError(ctypes.get_last_error())
    try:
        descriptor = msvcrt.open_osfhandle(handle, os.O_RDONLY)
    except Exception:
        kernel.CloseHandle(handle)
        raise
    try:
        return os.fdopen(descriptor, 'r', encoding='utf-8')
    except Exception:
        os.close(descriptor)
        raise


def read_bridge(path):
    for attempt in range(3):
        try:
            with open_shared_read(path) as stream:
                payload = stream.read()
            value = json.loads(payload)
            if not isinstance(value, dict):
                raise ValueError('Bridge root is not an object')
            return value
        except (PermissionError, json.JSONDecodeError):
            if attempt == 2:
                raise
            time.sleep(0.01 * (attempt + 1))
