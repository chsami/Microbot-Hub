"""Windows named-pipe channel to the LMS plugin (see PipeServer.java).

Loopback TCP goes through the Windows network stack, where filter drivers held the
controller's requests for exactly 10 or 20 seconds at a time. A named pipe never
enters that stack.

Frames: 4-byte big-endian length + UTF-8 JSON, both directions. Every read and write
is overlapped with a hard deadline, so a stuck pipe raises TimeoutError instead of
freezing the controller; the channel is then discarded and reopened.
"""
import json
import struct
import time

MAX_FRAME = 4 << 20

GENERIC_READ = 0x80000000
GENERIC_WRITE = 0x40000000
OPEN_EXISTING = 3
FILE_FLAG_OVERLAPPED = 0x40000000
ERROR_IO_PENDING = 997
ERROR_PIPE_BUSY = 231
ERROR_MORE_DATA = 234
ERROR_OPERATION_ABORTED = 995
WAIT_TIMEOUT = 258


class PipeSendError(OSError):
    """Raised when the request may or may not have reached the plugin."""


def _remaining(deadline):
    return max(0.0, deadline - time.monotonic())


class WinPipeChannel:
    def __init__(self, name, timeout):
        import _winapi
        self._w = _winapi
        deadline = time.monotonic() + timeout
        while True:
            try:
                self.handle = _winapi.CreateFile(name, GENERIC_READ | GENERIC_WRITE, 0, _winapi.NULL,
                                                 OPEN_EXISTING, FILE_FLAG_OVERLAPPED, _winapi.NULL)
                break
            except OSError as exc:
                if getattr(exc, 'winerror', None) != ERROR_PIPE_BUSY or _remaining(deadline) <= 0:
                    raise
                # All instances busy: wait for one to free up, within the deadline.
                try:
                    _winapi.WaitNamedPipe(name, max(1, int(_remaining(deadline) * 1000)))
                except OSError:
                    pass
        self.closed = False

    def _finish(self, ov, err, deadline):
        if err == ERROR_IO_PENDING:
            ms = int(_remaining(deadline) * 1000)
            if self._w.WaitForMultipleObjects([ov.event], False, ms) == WAIT_TIMEOUT:
                ov.cancel()
                try:
                    ov.GetOverlappedResult(True)
                except OSError:
                    pass
                raise TimeoutError('named pipe timed out')
        n, err = ov.GetOverlappedResult(True)
        if err not in (0, ERROR_MORE_DATA):
            raise OSError(err, 'named pipe I/O failed')
        return n

    def send(self, data, deadline):
        """A failure raised by WriteFile itself means nothing was queued (e.g. the plugin
        restarted and the pipe is broken): safe to retry elsewhere. A failure while the
        write is in flight is ambiguous and becomes PipeSendError."""
        sent = 0
        while sent < len(data):
            ov, err = self._w.WriteFile(self.handle, data[sent:], overlapped=True)
            try:
                sent += self._finish(ov, err, deadline)
            except OSError as exc:
                raise PipeSendError(str(exc)) from exc

    def recv_exact(self, size, deadline):
        chunks, got = [], 0
        while got < size:
            ov, err = self._w.ReadFile(self.handle, size - got, overlapped=True)
            n = self._finish(ov, err, deadline)
            if n == 0:
                raise ConnectionResetError('named pipe closed by the plugin')
            chunk = ov.getbuffer()[:n]
            chunks.append(bytes(chunk))
            got += n
        return b''.join(chunks)

    def close(self):
        if not self.closed:
            self.closed = True
            try:
                self._w.CloseHandle(self.handle)
            except OSError:
                pass


def exchange(channel, token, kind, body, timeout):
    """One request/response. Returns (status, payload).

    Raises OSError/TimeoutError before anything was written, PipeSendError after.
    """
    request = {'token': token, 'kind': kind}
    if body is not None:
        request['body'] = body
    data = json.dumps(request, separators=(',', ':')).encode('utf-8')
    deadline = time.monotonic() + timeout
    channel.send(struct.pack('>I', len(data)) + data, deadline)
    try:
        (length,) = struct.unpack('>I', channel.recv_exact(4, deadline))
        if length > MAX_FRAME:
            raise ValueError(f'frame too large: {length}')
        reply = json.loads(channel.recv_exact(length, deadline).decode('utf-8'))
    except (OSError, ValueError) as exc:
        raise PipeSendError(str(exc)) from exc
    return int(reply.get('status', 500)), reply.get('body')
