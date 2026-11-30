package net.runelite.client.plugins.microbot.scootslms;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinBase;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.ptr.IntByReference;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Windows named-pipe transport between the plugin and the Python controller.
 *
 * Why: loopback TCP (127.0.0.1) goes through the Windows network stack, where filter
 * drivers can hold packets. The controller saw requests frozen for exactly 10 or 20
 * seconds while both programs were idle. A named pipe never touches that stack.
 *
 * Wire format, both directions: 4-byte big-endian length, then UTF-8 JSON.
 *   request  {"token":"...","kind":"state"}  or  {"token":"...","kind":"input","body":{...}}
 *   response {"status":200|403|409|503,"body":{...}}
 *
 * The pipe rejects remote clients, the first instance is created with
 * FILE_FLAG_FIRST_PIPE_INSTANCE so no other process can squat the name, and every
 * request carries the same random token the HTTP fallback uses.
 */
final class PipeServer
{
    static final int INSTANCES = 4;
    static final int MAX_FRAME = 4 << 20;
    private static final int FILE_FLAG_FIRST_PIPE_INSTANCE = 0x00080000;
    private static final int ERROR_PIPE_CONNECTED = 535;
    private static final int ERROR_BROKEN_PIPE = 109;
    private static final int ERROR_PIPE_NOT_CONNECTED = 233;
    private static final int ERROR_NO_DATA = 232;
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(PipeServer.class);

    private final String name;
    private final byte[] token;
    private final Supplier<JsonObject> state;
    private final Function<byte[], JsonObject> input;
    private final List<Thread> workers = new ArrayList<>();
    private volatile boolean running;
    private volatile boolean firstCreated;

    PipeServer(String token, Supplier<JsonObject> state, Function<byte[], JsonObject> input)
    {
        this(newName(), token, state, input);
    }

    PipeServer(String name, String token, Supplier<JsonObject> state, Function<byte[], JsonObject> input)
    {
        this.name = name;
        this.token = token.getBytes(StandardCharsets.UTF_8);
        this.state = state;
        this.input = input;
    }

    static boolean supported()
    {
        return System.getProperty("os.name", "").toLowerCase().startsWith("windows");
    }

    static String newName()
    {
        byte[] random = new byte[12];
        new SecureRandom().nextBytes(random);
        StringBuilder hex = new StringBuilder();
        for (byte b : random) hex.append(String.format("%02x", b));
        return "\\\\.\\pipe\\lms-los-" + ProcessHandle.current().pid() + "-" + hex;
    }

    String name()
    {
        return name;
    }

    synchronized void start()
    {
        running = true;
        for (int i = 0; i < INSTANCES; i++)
        {
            Thread worker = new Thread(this::instanceLoop, "lms-pipe-" + i);
            worker.setDaemon(true);
            workers.add(worker);
        }
        // Create the first instance synchronously so the name is owned before endpoint.json advertises it.
        workers.get(0).start();
        long deadline = System.currentTimeMillis() + 2000;
        while (!firstCreated && System.currentTimeMillis() < deadline) {
            try { wait(5); } // Release startup monitor so lane zero can claim the pipe.
            catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
        }
        for (int i = 1; i < workers.size(); i++) workers.get(i).start();
    }

    synchronized void stop()
    {
        running = false;
        // Each worker may be parked in ConnectNamedPipe; connecting briefly releases it.
        for (int i = 0; i < workers.size(); i++)
        {
            WinNT.HANDLE poke = Kernel32.INSTANCE.CreateFile(name, WinNT.GENERIC_READ | WinNT.GENERIC_WRITE, 0, null, WinNT.OPEN_EXISTING, 0, null);
            if (poke != null && !WinBase.INVALID_HANDLE_VALUE.equals(poke)) Kernel32.INSTANCE.CloseHandle(poke);
        }
        workers.clear();
    }

    private void instanceLoop()
    {
        Kernel32 k32 = Kernel32.INSTANCE;
        while (running)
        {
            int openMode = WinBase.PIPE_ACCESS_DUPLEX;
            boolean claimFirst;
            synchronized (this) { claimFirst = !firstCreated; }
            if (claimFirst) openMode |= FILE_FLAG_FIRST_PIPE_INSTANCE;
            WinNT.HANDLE pipe = k32.CreateNamedPipe(name, openMode,
                WinBase.PIPE_TYPE_BYTE | WinBase.PIPE_READMODE_BYTE | WinBase.PIPE_WAIT | WinBase.PIPE_REJECT_REMOTE_CLIENTS,
                INSTANCES, 1 << 16, 1 << 16, 0, null);
            if (pipe == null || WinBase.INVALID_HANDLE_VALUE.equals(pipe))
            {
                log.warn("[LMS PIPE] CreateNamedPipe failed (error {}); retrying", k32.GetLastError());
                sleepQuietly(1000);
                continue;
            }
            if (claimFirst) synchronized (this) { firstCreated = true; notifyAll(); }
            try
            {
                boolean connected = k32.ConnectNamedPipe(pipe, null) || k32.GetLastError() == ERROR_PIPE_CONNECTED;
                if (connected && running) serve(new HandleInput(pipe), new HandleOutput(pipe));
            }
            catch (IOException | RuntimeException e)
            {
                log.debug("[LMS PIPE] Session ended: {}", e.toString());
            }
            finally
            {
                k32.DisconnectNamedPipe(pipe);
                k32.CloseHandle(pipe);
            }
        }
    }

    /** Serves frames until the client disconnects. Package-visible for tests on any OS. */
    void serve(InputStream in, OutputStream out) throws IOException
    {
        byte[] header = new byte[4];
        while (true)
        {
            if (!readFully(in, header)) return;
            int length = ByteBuffer.wrap(header).getInt();
            if (length < 0 || length > MAX_FRAME) throw new IOException("Bad frame length " + length);
            byte[] payload = new byte[length];
            if (!readFully(in, payload)) throw new EOFException("Truncated frame");
            byte[] response = dispatch(payload).getBytes(StandardCharsets.UTF_8);
            byte[] frame = ByteBuffer.allocate(4 + response.length).putInt(response.length).put(response).array();
            out.write(frame); // one write per frame
            out.flush();
        }
    }

    String dispatch(byte[] payload)
    {
        JsonObject request;
        try
        {
            request = new JsonParser().parse(new String(payload, StandardCharsets.UTF_8)).getAsJsonObject();
        }
        catch (RuntimeException bad)
        {
            return reply(400, error("Malformed request"));
        }
        String supplied = request.has("token") ? request.get("token").getAsString() : "";
        if (!MessageDigest.isEqual(token, supplied.getBytes(StandardCharsets.UTF_8))) return reply(403, error("Invalid local controller token"));
        String kind = request.has("kind") ? request.get("kind").getAsString() : "";
        if (kind.equals("state"))
        {
            JsonObject snapshot = state.get();
            return snapshot == null ? reply(503, error("No game snapshot yet")) : reply(200, snapshot.toString());
        }
        if (kind.equals("input") && request.has("body") && request.get("body").isJsonObject())
        {
            JsonObject answer = input.apply(request.get("body").toString().getBytes(StandardCharsets.UTF_8));
            boolean ok = answer.has("ok") && answer.get("ok").getAsBoolean();
            return reply(ok ? 200 : 409, answer.toString());
        }
        return reply(400, error("Unknown request kind"));
    }

    private static String error(String message)
    {
        JsonObject body = new JsonObject();
        body.addProperty("ok", false);
        body.addProperty("error", message);
        return body.toString();
    }

    private static String reply(int status, String bodyJson)
    {
        return "{\"status\":" + status + ",\"body\":" + bodyJson + "}";
    }

    private static boolean readFully(InputStream in, byte[] target) throws IOException
    {
        int got = 0;
        while (got < target.length)
        {
            int n = in.read(target, got, target.length - got);
            if (n < 0)
            {
                if (got == 0) return false;
                throw new EOFException("Truncated frame");
            }
            got += n;
        }
        return true;
    }

    private static void sleepQuietly(long millis)
    {
        try { Thread.sleep(millis); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    private static final class HandleInput extends InputStream
    {
        private final WinNT.HANDLE pipe;
        private final byte[] chunk = new byte[1 << 16];
        HandleInput(WinNT.HANDLE pipe) { this.pipe = pipe; }

        @Override public int read() throws IOException
        {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
        }

        @Override public int read(byte[] b, int off, int len) throws IOException
        {
            if (len == 0) return 0;
            IntByReference read = new IntByReference();
            int want = Math.min(len, chunk.length);
            if (!Kernel32.INSTANCE.ReadFile(pipe, chunk, want, read, null))
            {
                int err = Kernel32.INSTANCE.GetLastError();
                if (err == ERROR_BROKEN_PIPE || err == ERROR_PIPE_NOT_CONNECTED || err == ERROR_NO_DATA) return -1;
                throw new IOException("ReadFile failed: " + err);
            }
            if (read.getValue() == 0) return -1;
            System.arraycopy(chunk, 0, b, off, read.getValue());
            return read.getValue();
        }
    }

    private static final class HandleOutput extends OutputStream
    {
        private final WinNT.HANDLE pipe;
        HandleOutput(WinNT.HANDLE pipe) { this.pipe = pipe; }

        @Override public void write(int b) throws IOException { write(new byte[]{(byte) b}, 0, 1); }

        @Override public void write(byte[] b, int off, int len) throws IOException
        {
            byte[] data = off == 0 && len == b.length ? b : java.util.Arrays.copyOfRange(b, off, off + len);
            int sent = 0;
            while (sent < data.length)
            {
                byte[] rest = sent == 0 ? data : java.util.Arrays.copyOfRange(data, sent, data.length);
                IntByReference written = new IntByReference();
                if (!Kernel32.INSTANCE.WriteFile(pipe, rest, rest.length, written, null))
                    throw new IOException("WriteFile failed: " + Kernel32.INSTANCE.GetLastError());
                sent += written.getValue();
            }
        }
    }
}
