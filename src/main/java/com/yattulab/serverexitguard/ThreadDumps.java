package com.yattulab.serverexitguard;

import java.io.IOException;
import java.lang.management.LockInfo;
import java.lang.management.ManagementFactory;
import java.lang.management.MonitorInfo;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Thread dumps taken from inside the JVM, for finding out where a stop hangs.
 *
 * {@link ThreadInfo#toString()} cuts stacks off after eight frames, so the stacks are
 * formatted here in full.
 */
final class ThreadDumps {
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

    private ThreadDumps() {
    }

    /**
     * The stack of one thread, followed by the thread that holds the lock it waits for
     * (and so on along the chain, up to a few threads).
     */
    static String blockingChain(Thread thread) {
        ThreadMXBean mx = ManagementFactory.getThreadMXBean();
        StringBuilder out = new StringBuilder();
        long id = thread.threadId();
        for (int depth = 0; depth < 4 && id != -1; depth++) {
            ThreadInfo info = mx.getThreadInfo(new long[]{id}, true, true)[0];
            if (info == null) {
                break;
            }
            if (depth > 0) {
                out.append("--- which waits for ---\n");
            }
            append(out, info);
            long owner = info.getLockOwnerId();
            id = owner == id ? -1 : owner;
        }
        return out.toString();
    }

    /** Writes every thread's stack to logs/serverexitguard-threads-&lt;time&gt;.txt and returns the path. */
    static Path writeAll(String reason) throws IOException {
        ThreadMXBean mx = ManagementFactory.getThreadMXBean();
        StringBuilder out = new StringBuilder();
        out.append("Server Exit Guard thread dump, ").append(LocalDateTime.now()).append('\n');
        out.append("Reason: ").append(reason).append("\n\n");
        long[] deadlocked = mx.findDeadlockedThreads();
        if (deadlocked != null) {
            out.append("Deadlocked threads: ").append(deadlocked.length).append("\n\n");
            for (ThreadInfo info : mx.getThreadInfo(deadlocked, true, true)) {
                if (info != null) {
                    append(out, info);
                }
            }
            out.append("--- all threads ---\n\n");
        }
        for (ThreadInfo info : mx.dumpAllThreads(true, true)) {
            append(out, info);
        }

        Path dir = Path.of("logs");
        Files.createDirectories(dir);
        Path file = dir.resolve("serverexitguard-threads-" + LocalDateTime.now().format(FILE_TIME) + ".txt");
        Files.writeString(file, out, StandardCharsets.UTF_8);
        return file.toAbsolutePath().normalize();
    }

    /** Names of the live non-daemon threads, which are what keep the JVM running. */
    static String nonDaemonThreads() {
        StringBuilder out = new StringBuilder();
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.isAlive() && !thread.isDaemon()) {
                if (!out.isEmpty()) {
                    out.append(", ");
                }
                out.append('"').append(thread.getName()).append('"');
            }
        }
        return out.isEmpty() ? "(none)" : out.toString();
    }

    private static void append(StringBuilder out, ThreadInfo info) {
        out.append('"').append(info.getThreadName()).append("\" id=").append(info.getThreadId())
                .append(info.isDaemon() ? " daemon" : "").append(' ').append(info.getThreadState());
        if (info.getLockName() != null) {
            out.append(" on ").append(info.getLockName());
        }
        if (info.getLockOwnerName() != null) {
            out.append(" owned by \"").append(info.getLockOwnerName()).append("\" id=").append(info.getLockOwnerId());
        }
        out.append('\n');

        StackTraceElement[] stack = info.getStackTrace();
        MonitorInfo[] monitors = info.getLockedMonitors();
        for (int i = 0; i < stack.length; i++) {
            out.append("\tat ").append(stack[i]).append('\n');
            for (MonitorInfo monitor : monitors) {
                if (monitor.getLockedStackDepth() == i) {
                    out.append("\t- locked ").append(monitor).append('\n');
                }
            }
        }
        LockInfo[] synchronizers = info.getLockedSynchronizers();
        if (synchronizers.length > 0) {
            out.append("\tLocked synchronizers:\n");
            for (LockInfo lock : synchronizers) {
                out.append("\t- ").append(lock).append('\n');
            }
        }
        out.append('\n');
    }
}
