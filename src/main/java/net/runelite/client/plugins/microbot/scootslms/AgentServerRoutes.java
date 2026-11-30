package net.runelite.client.plugins.microbot.scootslms;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.plugins.microbot.agentserver.AgentServerPlugin;
import net.runelite.client.plugins.microbot.agentserver.handler.AgentHandler;

/**
 * Publishes the bot's state and input routes on Microbot's built-in Agent Server:
 *
 *   GET  /lms/state   latest game snapshot (same JSON the old bridge.json held)
 *   POST /lms/input   one controller command (same body the old /input took)
 *
 * The Agent Server's own AgentHandler does auth (X-Agent-Token), loopback-only and
 * Origin rejection, so these routes get the same protection as /state, /inventory etc.
 *
 * The Agent Server builds its route list privately and recreates its HttpServer when it
 * restarts (config change, "bind only while scripts active"), so this class re-attaches
 * whenever the server instance changes. Nothing here touches the disk.
 */
@Slf4j
final class AgentServerRoutes
{
    static final String STATE_PATH = "/lms/state";
    static final String INPUT_PATH = "/lms/input";

    private final PluginManager pluginManager;
    private final Supplier<JsonObject> snapshot;
    private final MicrobotInputServer input;
    private final Gson gson = new Gson();
    private ScheduledExecutorService checker;
    private volatile HttpServer attachedTo;
    private volatile boolean warnedMissing;

    AgentServerRoutes(PluginManager pluginManager, Supplier<JsonObject> snapshot, MicrobotInputServer input)
    {
        this.pluginManager = pluginManager;
        this.snapshot = snapshot;
        this.input = input;
    }

    /**
     * The JDK HTTP server writes response headers and body as two packets. With Nagle on
     * (the JDK default) the body waits for the client's delayed ACK: ~40 ms per call on
     * Linux, up to ~200 ms on Windows. That is far too slow for a 600 ms tick loop.
     * The switch is a JVM-wide static (-Dsun.net.httpserver.nodelay=true) that the Agent
     * Server has already read by the time this plugin starts, so flip it in place. It is
     * consulted for every newly accepted connection, so both the Agent Server and the
     * fallback server pick it up. If this ever fails, add the -D flag to the client's JVM.
     */
    static boolean enableTcpNoDelay()
    {
        System.setProperty("sun.net.httpserver.nodelay", "true");
        try
        {
            Field theUnsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
            theUnsafe.setAccessible(true);
            Object unsafe = theUnsafe.get(null);
            Field noDelay = Class.forName("sun.net.httpserver.ServerConfig").getDeclaredField("noDelay");
            Class<?> type = unsafe.getClass();
            Object base = type.getMethod("staticFieldBase", Field.class).invoke(unsafe, noDelay);
            long offset = (Long) type.getMethod("staticFieldOffset", Field.class).invoke(unsafe, noDelay);
            type.getMethod("putBooleanVolatile", Object.class, long.class, boolean.class).invoke(unsafe, base, offset, true);
            return (Boolean) type.getMethod("getBooleanVolatile", Object.class, long.class).invoke(unsafe, base, offset);
        }
        catch (Throwable t)
        {
            log.warn("[LMS AGENT] Could not enable TCP_NODELAY on the Agent Server; each call may take 40-200 ms. "
                + "Add -Dsun.net.httpserver.nodelay=true to the client's JVM options. ({})", t.toString());
            return false;
        }
    }

    void start()
    {
        if (enableTcpNoDelay()) log.info("[LMS AGENT] TCP_NODELAY enabled for Agent Server connections");
        checker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "lms-agent-routes");
            t.setDaemon(true);
            return t;
        });
        checker.scheduleWithFixedDelay(this::attachIfNeeded, 0, 2, TimeUnit.SECONDS);
    }

    void stop()
    {
        if (checker != null) checker.shutdownNow();
        HttpServer server = attachedTo;
        attachedTo = null;
        if (server != null)
        {
            for (String path : new String[]{STATE_PATH, INPUT_PATH})
            {
                try { server.removeContext(path); } catch (RuntimeException ignored) { }
            }
        }
    }

    boolean attached()
    {
        return attachedTo != null;
    }

    private void attachIfNeeded()
    {
        try
        {
            HttpServer server = currentAgentServer();
            if (server == null)
            {
                if (attachedTo != null) log.info("[LMS AGENT] Agent Server stopped; controller falls back to the plugin's own loopback server");
                attachedTo = null;
                if (!warnedMissing)
                {
                    warnedMissing = true;
                    log.warn("[LMS AGENT] Agent Server (TCP) not running. Enable '[M] Agent Server', bind mode TCP, and turn OFF 'bind only while scripts active'. Using the fallback server meanwhile.");
                }
                return;
            }
            if (server == attachedTo) return;
            server.createContext(STATE_PATH, new StateRoute(gson));
            server.createContext(INPUT_PATH, new InputRoute(gson));
            attachedTo = server;
            warnedMissing = false;
            log.info("[LMS AGENT] Routes {} and {} attached to the Agent Server on port {}", STATE_PATH, INPUT_PATH, server.getAddress().getPort());
        }
        catch (IllegalArgumentException alreadyThere)
        {
            // Contexts already exist on this server instance (e.g. plugin restarted quickly).
            attachedTo = currentAgentServerQuietly();
        }
        catch (Exception e)
        {
            log.debug("[LMS AGENT] Attach attempt failed", e);
        }
    }

    private HttpServer currentAgentServerQuietly()
    {
        try { return currentAgentServer(); } catch (Exception e) { return null; }
    }

    private HttpServer currentAgentServer() throws ReflectiveOperationException
    {
        for (Plugin plugin : pluginManager.getPlugins())
        {
            if (plugin instanceof AgentServerPlugin && pluginManager.isPluginEnabled(plugin))
            {
                Field field = AgentServerPlugin.class.getDeclaredField("server");
                field.setAccessible(true);
                return (HttpServer) field.get(plugin);
            }
        }
        return null;
    }

    private static void write(HttpExchange exchange, int status, String json) throws java.io.IOException
    {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, body.length);
        writeBody(exchange, body);
    }

    private static void writeBody(HttpExchange exchange, byte[] body) throws java.io.IOException
    {
        try (var out = exchange.getResponseBody()) { out.write(body); }
    }

    private final class StateRoute extends AgentHandler
    {
        StateRoute(Gson gson) { super(gson); }

        @Override public String getPath() { return STATE_PATH; }

        @Override
        protected void handleRequest(HttpExchange exchange) throws java.io.IOException
        {
            if (!"GET".equals(exchange.getRequestMethod())) { write(exchange, 405, "{\"ok\":false,\"error\":\"Use GET\"}"); return; }
            JsonObject latest = snapshot.get();
            if (latest == null) write(exchange, 503, "{\"ok\":false,\"error\":\"No game snapshot yet\"}");
            else write(exchange, 200, latest.toString());
        }
    }

    private final class InputRoute extends AgentHandler
    {
        InputRoute(Gson gson) { super(gson); }

        @Override public String getPath() { return INPUT_PATH; }

        @Override
        protected void handleRequest(HttpExchange exchange) throws java.io.IOException
        {
            if (!"POST".equals(exchange.getRequestMethod())) { write(exchange, 405, "{\"ok\":false,\"error\":\"Use POST\"}"); return; }
            JsonObject answer = input.process(exchange.getRequestBody().readNBytes(16385));
            write(exchange, answer.get("ok").getAsBoolean() ? 200 : 409, answer.toString());
        }
    }
}
