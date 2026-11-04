package com.cappielloantonio.tempo.util;

import java.util.ArrayList;
import java.util.List;

/**
 * Decides how to check which server address to use, and holds work that must wait for the answer.
 *
 * The local address is only ever tested through a client pinned to it (a probe), never by making
 * it the address in use first: away from home that sent every request to an address with no route
 * until the ping timed out. While a probe is outstanding the in-use address may still change, so
 * work that bakes the address in (the restored play queue's stream URLs) waits for it.
 *
 * Main thread only.
 */
public final class ServerAddressCheck {
    /** A LAN server answers in milliseconds; one that hasn't by now is not reachable. */
    public static final long PROBE_TIMEOUT_MS = 3000;

    /**
     * The connection check's deadline in seconds (B19, Tempus 8d215a7f): the configured base for a
     * local address, twice it (at most 10) for a public one. The local-address probe keeps its own
     * {@link #PROBE_TIMEOUT_MS}.
     */
    public static int pingTimeoutSeconds(int baseSeconds, boolean localAddress) {
        int base = Math.max(baseSeconds, 1);
        return localAddress ? base : Math.min(base * 2, 10);
    }

    public enum Action {
        /** No credentials, or a check is already outstanding. */
        NONE,
        /** Ping the local address through its own client; switch to it only if it answers. */
        PROBE_LOCAL,
        /** Ping the address in use, which is the public one. */
        PING_IN_USE
    }

    public interface Scheduler {
        void schedule(Runnable task, long delayMs);
    }

    public static Action decide(boolean hasCredentials, boolean checkInFlight, boolean localConfigured,
                                boolean inUseIsLocal, boolean switchWindowOpen) {
        if (!hasCredentials || checkInFlight) return Action.NONE;
        // In use and possibly unreachable now, or not in use and due another try
        if (localConfigured && (inUseIsLocal || switchWindowOpen)) return Action.PROBE_LOCAL;
        return Action.PING_IN_USE;
    }

    private final Scheduler scheduler;
    private final List<Runnable> waiting = new ArrayList<>();
    private boolean settling;

    public ServerAddressCheck(Scheduler scheduler) {
        this.scheduler = scheduler;
    }

    /** The in-use address may change until {@link #settle()}. */
    public void begin() {
        settling = true;
    }

    /** The in-use address is decided; runs everything that was waiting for it. */
    public void settle() {
        settling = false;
        List<Runnable> ready = new ArrayList<>(waiting);
        waiting.clear();
        for (Runnable task : ready) task.run();
    }

    /**
     * The check ended with no address to use (the server isn't Navidrome, and the app logs out):
     * what was waiting is dropped, not run for a login that is gone.
     */
    public void abandon() {
        settling = false;
        waiting.clear();
    }

    public boolean isSettling() {
        return settling;
    }

    /** Runs {@code task} now, or once the address is settled, but never later than {@code maxWaitMs}. */
    public void runWhenSettled(Runnable task, long maxWaitMs) {
        if (!settling) {
            task.run();
            return;
        }

        waiting.add(task);
        scheduler.schedule(() -> {
            if (waiting.remove(task)) task.run();
        }, maxWaitMs);
    }
}
