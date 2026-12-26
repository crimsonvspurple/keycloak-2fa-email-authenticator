package com.mesutpiskin.keycloak.auth.email.ds.login;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Five-minute rollup and alert loop. Started from the event-listener factory
 * and stopped on provider close.
 */
public final class DsLoginStatsTicker {

    private static ScheduledExecutorService executor;

    private DsLoginStatsTicker() {
    }

    static synchronized void start(DsLoginStats stats) {
        if (executor != null || stats == null) {
            return;
        }
        executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "ds-login-stats");
            thread.setDaemon(true);
            return thread;
        });
        executor.scheduleAtFixedRate(() -> {
            try {
                stats.tick();
            } catch (RuntimeException ignored) {
                // The next tick still runs.
            }
        }, 5, 5, TimeUnit.MINUTES);
    }

    static synchronized void stop() {
        if (executor == null) {
            return;
        }
        executor.shutdownNow();
        executor = null;
    }

    static synchronized boolean running() {
        return executor != null && !executor.isShutdown();
    }
}
