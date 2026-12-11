# Server Exit Guard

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

## Settings

JVM system properties (with the itzg/minecraft-server image, use `JVM_DD_OPTS`):

| Property | Default | Meaning |
|---|---|---|
| `serverexitguard.deadGraceSeconds` | 60 | How long a dead server thread may leave the JVM running |
| `serverexitguard.stopGraceSeconds` | 300 | How long a stop may take while the server thread is alive |
| `serverexitguard.selfTest` | false | Test only: crash the server 30 s after startup and keep the JVM alive |
| `serverexitguard.selfTestMode` | `dead` | Test only: `hang` also blocks the server thread while stopping |

Never enable the self test on a real server.

## Build

```
./gradlew build
```

The jar is written to `build/libs/`. It is server-only: clients don't need it.
