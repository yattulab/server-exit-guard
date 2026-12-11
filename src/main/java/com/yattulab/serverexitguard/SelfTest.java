package com.yattulab.serverexitguard;

import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Reproduces a half-stopped server on purpose, for testing on a throwaway server only.
 *
 * Enabled with {@code -Dserverexitguard.selfTest=true}. 30 seconds after startup it
 * throws from a server tick, which crashes the server, and then makes the shutdown
 * save fail the way a broken sub-level save does ("Exception stopping the server"):
 * <ul>
 *   <li>{@code -Dserverexitguard.selfTestMode=throw} (default): throws while saving a level.</li>
 *   <li>{@code -Dserverexitguard.selfTestMode=hang}: blocks the server thread while saving.</li>
 * </ul>
 * A non-daemon thread that never ends is also started, standing in for whatever keeps
 * the JVM alive after such a crash.
 */
final class SelfTest {
    private static final long CRASH_AFTER_MS = 30_000;

    private SelfTest() {
    }

    static void start(MinecraftServer server) {
        boolean hang = "hang".equals(System.getProperty("serverexitguard.selfTestMode"));
        long crashAt = System.currentTimeMillis() + CRASH_AFTER_MS;
        AtomicBoolean crashed = new AtomicBoolean();
        ServerExitGuard.LOGGER.warn("SELF TEST: the server will crash in {} s (mode {})",
                CRASH_AFTER_MS / 1000, hang ? "hang" : "throw");

        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> {
            if (System.currentTimeMillis() < crashAt) {
                return;
            }
            crashed.set(true);
            Thread keeper = new Thread(SelfTest::sleepForever, "ServerExitGuard-selftest-keeper");
            keeper.setDaemon(false);
            keeper.start();
            throw new IllegalStateException("ServerExitGuard self test crash");
        });

        NeoForge.EVENT_BUS.addListener((LevelEvent.Save event) -> {
            if (!crashed.get()) {
                return;
            }
            if (hang) {
                ServerExitGuard.LOGGER.warn("SELF TEST: blocking the server thread while saving");
                sleepForever();
            }
            throw new IllegalStateException("ServerExitGuard self test: failed while saving");
        });
    }

    private static void sleepForever() {
        while (true) {
            try {
                Thread.sleep(Long.MAX_VALUE);
            } catch (InterruptedException ignored) {
            }
        }
    }
}
