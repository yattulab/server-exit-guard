package com.yattulab.serverexitguard;

import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.slf4j.Logger;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Ends the JVM when the dedicated server has stopped but the process keeps running.
 *
 * Some crashes leave the server half-stopped: the shutdown save throws, the server
 * thread gives up, and other non-daemon threads (RCON and so on) keep the JVM alive.
 * The container then looks like it is running, so its restart policy never kicks in.
 * Exiting the JVM lets the restart policy bring the server back.
 *
 * Two cases are handled:
 * <ul>
 *   <li>The server thread has ended but the JVM is still running after
 *       {@code serverexitguard.deadGraceSeconds} (default 60). A clean stop exits
 *       long before that.</li>
 *   <li>The server has been stopping, with its thread still alive, for longer than
 *       {@code serverexitguard.stopGraceSeconds} (default 300). This covers a shutdown
 *       that hangs. Keep it longer than the container's stop timeout, so a normal
 *       {@code docker stop} is never cut short by this mod.</li>
 * </ul>
 * Both values are JVM system properties ({@code -Dserverexitguard.deadGraceSeconds=...}).
 */
@Mod(ServerExitGuard.MODID)
public final class ServerExitGuard {
    public static final String MODID = "serverexitguard";
    static final Logger LOGGER = LogUtils.getLogger();

    private static final long DEAD_GRACE_MS = seconds("serverexitguard.deadGraceSeconds", 60);
    private static final long STOP_GRACE_MS = seconds("serverexitguard.stopGraceSeconds", 300);
    private static final long CHECK_EVERY_MS = 5_000;
    // If System.exit() hangs in a shutdown hook, halt after this long.
    private static final long HALT_AFTER_MS = 30_000;
    private static final int EXIT_CODE = 1;

    private static final AtomicBoolean ARMED = new AtomicBoolean();

    public ServerExitGuard() {
        NeoForge.EVENT_BUS.addListener(ServerExitGuard::serverStarted);
    }

    private static void serverStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        if (!server.isDedicatedServer() || !ARMED.compareAndSet(false, true)) {
            return;
        }

        Thread serverThread = server.getRunningThread();
        Thread watcher = new Thread(() -> watch(server, serverThread), "ServerExitGuard");
        watcher.setDaemon(true);
        watcher.start();
        LOGGER.info("Watching the server thread (exit {} s after it ends, or {} s into a hung stop)",
                DEAD_GRACE_MS / 1000, STOP_GRACE_MS / 1000);

        if (Boolean.getBoolean("serverexitguard.selfTest")) {
            SelfTest.start(server);
        }
    }

    private static void watch(MinecraftServer server, Thread serverThread) {
        long deadSince = 0;
        long stoppingSince = 0;

        while (true) {
            try {
                Thread.sleep(CHECK_EVERY_MS);
            } catch (InterruptedException e) {
                return;
            }

            long now = System.currentTimeMillis();
            if (!serverThread.isAlive()) {
                if (deadSince == 0) {
                    deadSince = now;
                    LOGGER.warn("The server thread has ended; exiting in {} s unless the JVM exits first",
                            DEAD_GRACE_MS / 1000);
                }
                if (now - deadSince >= DEAD_GRACE_MS) {
                    exit("the server thread ended " + (now - deadSince) / 1000 + " s ago but the JVM is still running");
                    return;
                }
            } else if (!server.isRunning() || server.isStopped()) {
                // A normal stop clears isRunning(); after a crash only isStopped() is set.
                if (stoppingSince == 0) {
                    stoppingSince = now;
                }
                if (now - stoppingSince >= STOP_GRACE_MS) {
                    exit("the server has been stopping for " + (now - stoppingSince) / 1000 + " s");
                    return;
                }
            } else {
                stoppingSince = 0;
            }
        }
    }

    private static void exit(String reason) {
        String message = "[ServerExitGuard] Ending the JVM: " + reason;
        LOGGER.error(message);
        // The log may not be flushed if the JVM has to be halted, so also write to stderr.
        System.err.println(message);
        System.err.flush();

        Thread halter = new Thread(() -> {
            try {
                Thread.sleep(HALT_AFTER_MS);
            } catch (InterruptedException ignored) {
            }
            System.err.println("[ServerExitGuard] System.exit did not finish; halting");
            System.err.flush();
            Runtime.getRuntime().halt(EXIT_CODE);
        }, "ServerExitGuard-halt");
        halter.setDaemon(true);
        halter.start();

        System.exit(EXIT_CODE);
    }

    private static long seconds(String property, long fallback) {
        return Math.max(1, Long.getLong(property, fallback)) * 1000;
    }
}
