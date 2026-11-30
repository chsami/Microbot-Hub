"""Windows controller ownership without starting game input."""
import ctypes
from ctypes import wintypes


def kernel_api():
    kernel=ctypes.WinDLL('kernel32',use_last_error=True)
    kernel.CreateMutexW.argtypes=[ctypes.c_void_p,wintypes.BOOL,wintypes.LPCWSTR]
    kernel.CreateMutexW.restype=wintypes.HANDLE
    kernel.OpenProcess.argtypes=[wintypes.DWORD,wintypes.BOOL,wintypes.DWORD]
    kernel.OpenProcess.restype=wintypes.HANDLE
    kernel.WaitForSingleObject.argtypes=[wintypes.HANDLE,wintypes.DWORD]
    kernel.WaitForSingleObject.restype=wintypes.DWORD
    kernel.CloseHandle.argtypes=[wintypes.HANDLE]
    kernel.CloseHandle.restype=wintypes.BOOL
    return kernel


class ControllerLease:
    def __init__(self,name=r'Local\LMSCompanionController'):
        self.kernel=kernel_api()
        ctypes.set_last_error(0)
        self.handle=self.kernel.CreateMutexW(None,False,name)
        error=ctypes.get_last_error()
        if not self.handle:raise OSError(error,'Cannot create controller ownership lock')
        self.acquired=error!=183
        if not self.acquired:self.close()
    def close(self):
        if self.handle:self.kernel.CloseHandle(self.handle);self.handle=None


def process_alive(pid):
    kernel=kernel_api()
    handle=kernel.OpenProcess(0x00100000,False,pid)  # SYNCHRONIZE, no process mutation rights.
    if not handle:return False
    try:return kernel.WaitForSingleObject(handle,0)==258
    finally:kernel.CloseHandle(handle)


class ControllerGroupLease:
    """Reserve the existing controller names without modifying either sibling."""
    def __init__(self,factory=ControllerLease):
        self.leases=[]
        self.acquired=False
        try:
            for name in (r'Local\LMSMicrobotController',r'Local\LMSTickTestController',r'Local\LMSBeta3Controller'):
                lease=factory(name=name)
                self.leases.append(lease)
                if not lease.acquired:
                    self.close()
                    return
            self.acquired=True
        except Exception:
            self.close()
            raise
    def close(self):
        for lease in reversed(self.leases):lease.close()
        self.leases=[]
