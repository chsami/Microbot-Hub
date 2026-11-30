"""Client for the LMS plugin.

Preferred route Windows named pipe advertised in runtime/endpoint.json ("pipe").
                  Bypasses the Windows network stack, where loopback HTTP requests were
                  being held for exactly 10/20 s. See pipe_channel.py / PipeServer.java.
Agent route     Agent Server (default 127.0.0.1:8081, token in ~/.runelite/.agent-token)
                  GET  /lms/state   live game snapshot (what bridge.json used to hold)
                  POST /lms/input   one controller command
Fallback route  the plugin's own loopback server (runtime/endpoint.json)
                  GET  /state, POST /input

Nothing is read from or written to disk per tick. Connections are kept alive per thread.
An input request is never retried once it may have reached the client, so a dropped
connection can't turn into a double click; it surfaces as InputBlocked instead.
"""
from connection_diagnostics import diagnostics
import pipe_channel
import http.client
import json
import os
import socket
import threading
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LEGACY_ENDPOINT = ROOT / 'runtime' / 'endpoint.json'
AGENT_BRIDGE_CONFIG = Path.home() / '.microbot' / 'agent-bridge' / 'config.json'
DEFAULT_AGENT_PORT = 8081
DEFAULT_TOKEN_FILE = Path.home() / '.runelite' / '.agent-token'
STATE_TIMEOUT = 1.0
INPUT_TIMEOUT = 2.5
IDLE_REOPEN_SECONDS = 5.0
REDISCOVER_SECONDS = 2.0


class ClientUnavailable(ConnectionError):
    """No route to the plugin right now (client closed, plugin off, Agent Server off)."""


class CommandRejected(Exception):
    """The plugin answered and refused the command (paused, stale, invalid...)."""


class _NoDelayConnection(http.client.HTTPConnection):
    def connect(self):
        # This transport is loopback-only. Avoid getaddrinfo, whose Windows
        # resolver/provider work is outside socket.create_connection's timeout.
        if self.host != '127.0.0.1' or self._tunnel_host:
            raise OSError('Only direct numeric loopback is supported')
        sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        try:
            sock.settimeout(self.timeout)
            sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            diagnostics.stage('socket_connect')
            sock.connect(('127.0.0.1', self.port))
            diagnostics.stage('send_request')
        except BaseException:
            sock.close()
            raise
        self.sock = sock


class Route:
    def __init__(self, name, port, headers, state_path, input_path, pipe=None):
        self.name, self.port, self.headers = name, int(port), dict(headers)
        self.state_path, self.input_path = state_path, input_path
        self.pipe = pipe

    def __repr__(self):
        return f"Route({self.name}:{self.pipe or self.port})"


ROUTE_PREFERENCE = {'pipe': 0, 'fallback': 1, 'agent': 2}


def _open_pipe(name, timeout):
    try:
        return pipe_channel.WinPipeChannel(name, timeout)
    except ImportError as exc:  # not Windows
        raise OSError('named pipes need Windows') from exc


def _read_json(path):
    try:
        return json.loads(Path(path).read_text(encoding='utf-8-sig'))
    except (OSError, ValueError):
        return None


def agent_route():
    port, token_file = DEFAULT_AGENT_PORT, DEFAULT_TOKEN_FILE
    config = _read_json(AGENT_BRIDGE_CONFIG) or {}
    if config.get('port'):
        port = int(config['port'])
    if config.get('token_file'):
        token_file = Path(os.path.expanduser(config['token_file']))
    port = int(os.environ.get('MICROBOT_AGENT_PORT', port))
    token = os.environ.get('MICROBOT_AGENT_TOKEN') or (config.get('token') or '').strip()
    if not token:
        try:
            token = token_file.read_text(encoding='utf-8').strip()
        except OSError:
            return None
    if not token:
        return None
    return Route('agent', port, {'X-Agent-Token': token}, '/lms/state', '/lms/input')


def pipe_route(endpoint_path=LEGACY_ENDPOINT):
    endpoint = _read_json(endpoint_path)
    if not isinstance(endpoint, dict) or not endpoint.get('pipe') or 'token' not in endpoint:
        return None
    return Route('pipe', 0, {'token': endpoint['token']}, 'state', 'input', pipe=endpoint['pipe'])


def legacy_route(endpoint_path=LEGACY_ENDPOINT):
    endpoint = _read_json(endpoint_path)
    if not isinstance(endpoint, dict) or 'port' not in endpoint or 'token' not in endpoint:
        return None
    return Route('fallback', endpoint['port'], {'X-LMS-Token': endpoint['token']}, '/state', '/input')


class LmsClient:
    def __init__(self, route_factories=None, pipe_opener=None):
        self.route_factories = route_factories or (pipe_route, agent_route, legacy_route)
        self.pipe_opener = pipe_opener or _open_pipe
        self._local = threading.local()
        self._lock = threading.Lock()
        self._routes = []
        self._discovered_at = 0.0
        self.active = None

    # ---- discovery -------------------------------------------------------
    def routes(self, force=False):
        diagnostics.stage("route_discovery")
        try:
            return self._discover_routes(force)
        finally:
            diagnostics.finish()

    def _discover_routes(self, force=False):
        with self._lock:
            if force or not self._routes or time.monotonic() - self._discovered_at > REDISCOVER_SECONDS:
                found = [factory() for factory in self.route_factories]
                self._routes = [route for route in found if route is not None]
                self._discovered_at = time.monotonic()
            ordered = list(self._routes)
        # The pipe always comes first: it is immune to the network-stack stalls. Then the
        # route that worked last, then the configured order.
        active = self.active.name if self.active is not None else None
        ordered.sort(key=lambda r: (r.name != 'pipe', r.name != active))
        return ordered

    # ---- transport -------------------------------------------------------
    def _connection(self, route, timeout):
        pool = getattr(self._local, 'pool', None)
        if pool is None:
            pool = self._local.pool = {}
        key = (route.name, route.port)
        conn, last = pool.get(key, (None, 0.0))
        if conn is not None and time.monotonic() - last > IDLE_REOPEN_SECONDS:
            conn.close()
            conn = None
        if conn is None:
            conn = _NoDelayConnection('127.0.0.1', route.port, timeout=timeout)
        conn.timeout = timeout
        if conn.sock is not None:
            conn.sock.settimeout(timeout)
        pool[key] = (conn, time.monotonic())
        return conn

    def _drop(self, route):
        pool = getattr(self._local, 'pool', {})
        conn, _ = pool.pop((route.name, route.pipe or route.port), (None, 0.0))
        if conn is not None:
            conn.close()

    def _pipe_exchange(self, route, method, body, timeout):
        pool = getattr(self._local, 'pool', None)
        if pool is None:
            pool = self._local.pool = {}
        key = (route.name, route.pipe)
        channel, _ = pool.get(key, (None, 0.0))
        if channel is None or getattr(channel, 'closed', False):
            diagnostics.stage('pipe_open', route.name)
            try:
                channel = self.pipe_opener(route.pipe, timeout)
            except (OSError, TimeoutError) as exc:
                raise _SendError(False, exc) from exc
        pool[key] = (channel, time.monotonic())
        kind = 'state' if method == 'GET' else 'input'
        try:
            diagnostics.stage('pipe_exchange', route.name)
            return pipe_channel.exchange(channel, route.headers['token'], kind, body, timeout)
        except pipe_channel.PipeSendError as exc:
            self._drop(route)
            raise _SendError(True, exc) from exc
        except (OSError, TimeoutError, ValueError) as exc:
            self._drop(route)
            raise _SendError(False, exc) from exc

    def _exchange(self, route, method, path, body, timeout):
        """Returns (status, payload). Raises (sent, exc) via _SendError on transport failure."""
        diagnostics.stage("connection_setup", route.name)
        try:
            return self._exchange_traced(route, method, path, body, timeout)
        except BaseException as exc:
            diagnostics.finish(exc)
            raise
        finally:
            diagnostics.finish()

    def _exchange_traced(self, route, method, path, body, timeout):
        if route.pipe:
            return self._pipe_exchange(route, method, body, timeout)
        conn = self._connection(route, timeout)
        headers = dict(route.headers, Accept='application/json')
        data = None
        if body is not None:
            data = json.dumps(body).encode('utf-8')
            headers['Content-Type'] = 'application/json'
        sent = False
        try:
            diagnostics.stage("send_request_or_connect", route.name)
            conn.request(method, path, body=data, headers=headers)
            sent = True
            diagnostics.stage("response_headers", route.name)
            response = conn.getresponse()
            diagnostics.stage("response_body", route.name)
            raw = response.read()
        except (OSError, http.client.HTTPException) as exc:
            self._drop(route)
            raise _SendError(sent, exc) from exc
        try:
            payload = json.loads(raw.decode('utf-8')) if raw else {}
        except ValueError:
            payload = {}
        return response.status, payload

    # ---- public API ------------------------------------------------------
    def _candidates(self):
        """Known routes first; if they all fail, freshly discovered ones not tried yet."""
        tried = []
        for route in self.routes():
            tried.append((route.name, route.port, tuple(sorted(route.headers.items()))))
            yield route
        for route in self.routes(force=True):
            if (route.name, route.port, tuple(sorted(route.headers.items()))) not in tried:
                yield route

    def state(self):
        """Latest snapshot dict. Raises ClientUnavailable if no route answers."""
        errors = []
        for route in self._candidates():
            try:
                status, payload = self._exchange(route, 'GET', route.state_path, None, STATE_TIMEOUT)
            except _SendError as failure:
                errors.append(f"{route.name}: {failure.error}")
                continue
            if status == 200 and isinstance(payload, dict):
                self.active = route
                diagnostics.observe(payload)
                payload.setdefault('state_route', route.name)
                return payload
            detail = payload.get('error', '') if isinstance(payload, dict) else ''
            errors.append(f"{route.name}: HTTP {status} {detail}".strip())
        raise ClientUnavailable('; '.join(errors) or 'No Agent Server token and no plugin endpoint found')

    def command(self, op, **fields):
        """Run one controller command. Returns the answer dict, raises CommandRejected/ClientUnavailable."""
        body = dict(op=op, created_ms=int(time.time() * 1000), **fields)
        errors = []
        heartbeat = op == 'status'
        # Do not exhaust _candidates(): its second pass forces discovery/file I/O.
        # Heartbeats use an immutable copy of already discovered routes and never
        # wait for another thread's route-discovery lock after initial startup.
        cached = list(self._routes) if heartbeat else []
        candidates = sorted(cached or self.routes(), key=lambda r: ROUTE_PREFERENCE.get(r.name, 9)) if heartbeat else self._candidates()
        for route in candidates:
            try:
                status, payload = self._exchange(route, 'POST', route.input_path, body, 0.6 if heartbeat else INPUT_TIMEOUT)
            except _SendError as failure:
                if failure.sent and not heartbeat:
                    # The command may have reached the client. Never retry it elsewhere.
                    raise ClientUnavailable(f"Connection lost after sending {op} via {route.name}; not retried") from failure.error
                errors.append(f"{route.name}: {failure.error}")
                continue
            if status == 404:
                # Route not attached (or token mismatch): the command did not run. Try the next route.
                errors.append(f"{route.name}: route not available")
                continue
            if not heartbeat:
                self.active = route
            if not isinstance(payload, dict):
                raise CommandRejected('Microbot command rejected')
            if not payload.get('ok'):
                raise CommandRejected(payload.get('error') or 'Microbot command rejected')
            return payload
        raise ClientUnavailable('; '.join(errors) or 'Microbot plugin connection unavailable')


class _SendError(Exception):
    def __init__(self, sent, error):
        super().__init__(str(error))
        self.sent, self.error = sent, error


_default = None
_default_lock = threading.Lock()


def default_client():
    global _default
    with _default_lock:
        if _default is None:
            _default = LmsClient()
        return _default


def read_live_state():
    return default_client().state()


def snapshot_age_seconds(snapshot, now=None):
    """Age of a snapshot from its own timestamps (replaces bridge.json mtime)."""
    now = time.time() if now is None else now
    stamps = [snapshot.get(key) for key in ('control_observed_ms', 'timestamp_ms')]
    stamps = [s for s in stamps if isinstance(s, (int, float)) and s > 0]
    if not stamps:
        return None
    return max(0.0, now - max(stamps) / 1000.0)


class ApiSnapshotSource:
    """Snapshot source for read-only monitors (agent_bridge.py). Returns (snapshot, age_seconds)."""

    def __init__(self, client=None):
        self.client = client or LmsClient()

    def read(self):
        try:
            snapshot = self.client.state()
        except ClientUnavailable:
            return {}, None
        return snapshot, snapshot_age_seconds(snapshot)


class FileSnapshotSource:
    """Old bridge.json file, kept for offline replays and tests."""

    def __init__(self, path):
        self.path = Path(path)

    def read(self):
        try:
            if self.path.stat().st_size > 8_000_000:
                return {}, None
            raw = json.loads(self.path.read_text(encoding='utf-8-sig'))
            age = max(0.0, time.time() - self.path.stat().st_mtime)
        except (OSError, ValueError):
            return {}, None
        return (raw if isinstance(raw, dict) else {}), age
