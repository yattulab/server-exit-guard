# Server Exit Guard

[日本語](README.ja.md)

A server-only NeoForge mod (Minecraft 1.21.1) that ends the JVM when the dedicated server
has stopped but the process keeps running.

Some crashes leave the server half-stopped. The shutdown save throws, the server thread gives
up, and other threads (RCON and so on) keep the JVM alive. The container then still looks like
it is running, so Docker's restart policy never restarts it. This mod watches the server thread
and exits the JVM in that state, so `restart: unless-stopped` (or `always`) brings the server back.

## What it does

After the server has started, a background thread checks every 5 seconds:

| State | Action |
|---|---|
| The server thread has ended, but the JVM is still running after 60 s | `System.exit(1)` |
| The server has been stopping for 300 s while its thread is still alive (hung shutdown) | `System.exit(1)` |

If `System.exit` itself hangs in a shutdown hook, the JVM is halted 30 s later. A normal stop
exits long before either limit, so it is not affected. Keep the stop limit longer than the
container's stop timeout (`stop_grace_period`), so `docker stop` is never cut short.

It does not cover failures before the server has started (for example a mod that fails to
load), because it only starts watching once the server is up.

### Finding out where a stop hangs

When a stop has taken 30 s, the guard logs the server thread's stack, followed by the thread that
holds the lock it waits for (if any). It does this again every 30 s while the stop goes on. The first
time, it also writes the stacks of all threads to `logs/serverexitguard-threads-<time>.txt`. The dump
is taken inside the JVM, so no `jstack` or signal is needed. If the server thread has ended but the JVM
keeps running, the guard logs which non-daemon threads are keeping it alive before it exits.

## Installation

Put `serverexitguard-neoforge-1.21.1-<version>.jar` from the
[Releases](https://github.com/yattulab/server-exit-guard/releases) into the server's `mods/` folder.
It only runs on a dedicated server, so clients don't need it. Make sure the container restarts on exit,
for example with Docker Compose:

```yaml
services:
  minecraft:
    image: itzg/minecraft-server
    restart: unless-stopped
```

When the guard ends the JVM, it logs the reason, also writes it to stderr, and exits with code 1.

## Settings

JVM system properties (with the itzg/minecraft-server image, use `JVM_DD_OPTS`):

| Property | Default | Meaning |
|---|---|---|
| `serverexitguard.deadGraceSeconds` | 60 | How long a dead server thread may leave the JVM running |
| `serverexitguard.stopGraceSeconds` | 300 | How long a stop may take while the server thread is alive |
| `serverexitguard.dumpAfterSeconds` | 30 | How long a stop may take before the threads are recorded (0 turns this off) |
| `serverexitguard.dumpEverySeconds` | 30 | How often the server thread is logged again while the stop goes on |
| `serverexitguard.selfTest` | false | Test only: crash the server 30 s after startup and keep the JVM alive |
| `serverexitguard.selfTestMode` | `throw` | Test only: `throw` makes the shutdown save throw, `hang` blocks the server thread while saving |

Never enable the self test on a real server.

## Building

Install JDK 21 and run `./gradlew build`. The jar ends up in `build/libs/`. GitHub Actions builds every
push and uploads the jar.

## License

[Apache License 2.0](LICENSE). The Gradle build files are based on the NeoForge mod template, which is
MIT-licensed (see [TEMPLATE_LICENSE.txt](TEMPLATE_LICENSE.txt)).
