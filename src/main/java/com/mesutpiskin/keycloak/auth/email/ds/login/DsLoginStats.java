package com.mesutpiskin.keycloak.auth.email.ds.login;

import java.time.Clock;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

import org.keycloak.events.Event;

/**
 * Process-wide login counters, rollups, and alerts. Callers wrap every hook in
 * try/catch so a stats failure cannot break a login.
 */
public final class DsLoginStats {

    private static volatile DsLoginStats instance;

    private final DsLoginStatsConfig config;
    private final Clock clock;
    private final DsLoginRingBuffer buffer = new DsLoginRingBuffer();
    private final DsLoginBaseline baseline = new DsLoginBaseline();
    private final DsLoginAlertRules rules;
    private final DsLoginSlackAlert slack;
    private final Instant startedAt;
    private long lastHourEmitted = Long.MIN_VALUE;
    private String lastDailyEmitted = "";

    DsLoginStats(DsLoginStatsConfig config, Clock clock, DsLoginSlackAlert slack) {
        this.config = config;
        this.clock = clock;
        this.slack = slack;
        this.rules = new DsLoginAlertRules(config);
        this.startedAt = clock.instant();
        this.baseline.load(config.logFile);
        this.baseline.dropOld(startedAt);
    }

    public static void start() {
        start(DsLoginStatsConfig.fromEnv(), Clock.systemUTC(), null);
    }

    static synchronized void start(DsLoginStatsConfig config, Clock clock, DsLoginSlackAlert slack) {
        if (instance != null || config == null || !config.enabled) {
            return;
        }
        DsLoginSlackAlert notifier = slack != null ? slack : new DsLoginSlackAlert(config.slackWebhook);
        instance = new DsLoginStats(config, clock, notifier);
        DsLoginStatsTicker.start(instance);
    }

    public static synchronized void stop() {
        DsLoginStatsTicker.stop();
        instance = null;
    }

    static DsLoginStats current() {
        return instance;
    }

    public static void record(Event event) {
        record(event, DsLoginVisit.PLAIN);
    }

    public static void record(Event event, DsLoginVisit visit) {
        DsLoginStats stats = instance;
        if (stats == null) {
            return;
        }
        try {
            stats.accept(DsLoginClassifier.classify(event, visit), stats.clock.millis());
        } catch (RuntimeException ignored) {
            // Login continues.
        }
    }

    public static void emailSend(String kind, boolean success, int status) {
        DsLoginStats stats = instance;
        if (stats == null) {
            return;
        }
        try {
            stats.acceptSend(kind, success, status, stats.clock.millis());
        } catch (RuntimeException ignored) {
            // Login continues.
        }
    }

    public static void emailCodeRejected() {
        DsLoginStats stats = instance;
        if (stats == null) {
            return;
        }
        try {
            stats.accept(DsLoginClassifier.emailCodeRejected(), stats.clock.millis());
        } catch (RuntimeException ignored) {
            // Login continues.
        }
    }

    public static void brokerNoise() {
        DsLoginStats stats = instance;
        if (stats == null) {
            return;
        }
        try {
            stats.accept(new DsLoginClassifier.Result(
                    DsLoginClassifier.Bucket.NOISE, "idp", "-", "cookie_not_found"), stats.clock.millis());
        } catch (RuntimeException ignored) {
            // Login continues.
        }
    }

    void accept(DsLoginClassifier.Result result, long epochMillis) {
        buffer.add(epochMillis, result);
    }

    void acceptSend(String kind, boolean success, int status, long epochMillis) {
        DsLoginClassifier.Result result = DsLoginClassifier.emailSend(kind, success, status);
        if (!success) {
            buffer.add(epochMillis, result);
            // A 400 is an address that does not exist, such as one with two dots in a row. Mail works.
            if ("login-code".equals(kind) && result.bucket() == DsLoginClassifier.Bucket.SYSTEM) {
                buffer.addLoginCodeSendFail(epochMillis);
            }
        }
    }

    void tick() {
        Instant now = clock.instant();
        emitRollups(now);
        List<DsLoginAlertRules.Alert> alerts = rules.evaluate(now, startedAt, buffer, baseline);
        for (DsLoginAlertRules.Alert alert : alerts) {
            String prefix = alert.recovery() ? "recovery" : "alert";
            DsLoginStatsLog.LOG.infof("login %s rule=%s scope=%s %s", prefix, alert.rule(), alert.scope(), alert.text());
            slack.send(alert.text());
        }
    }

    DsLoginRingBuffer buffer() {
        return buffer;
    }

    DsLoginBaseline baseline() {
        return baseline;
    }

    DsLoginAlertRules rules() {
        return rules;
    }

    Instant startedAt() {
        return startedAt;
    }

    List<DsLoginAlertRules.Alert> evaluate() {
        return rules.evaluate(clock.instant(), startedAt, buffer, baseline);
    }

    private void emitRollups(Instant now) {
        long hour = DsLoginRingBuffer.minuteOf(now.toEpochMilli()) / 60;
        if (hour != lastHourEmitted) {
            lastHourEmitted = hour;
            Instant hourEnd = Instant.ofEpochMilli(hour * 3_600_000L);
            emitWindow("1h", hourEnd, 60);
            baseline.dropOld(now);
            emitWindow("24h", now, 24 * 60);
        }
        ZonedDateTime berlin = now.atZone(DsLoginStatsConfig.ZONE);
        if (berlin.getHour() == 8) {
            String day = berlin.toLocalDate().toString();
            if (!day.equals(lastDailyEmitted)) {
                lastDailyEmitted = day;
                emitWindow("1d", now, 24 * 60);
            }
        }
    }

    private void emitWindow(String window, Instant at, int minutes) {
        long nowMs = at.toEpochMilli();
        emit(window, "all", "all", buffer.window(nowMs, minutes), at);
        Set<String> providers = buffer.providers(nowMs, minutes);
        for (String provider : providers) {
            emit(window, "provider", provider, buffer.window(nowMs, minutes, provider, null), at);
        }
        Set<String> clients = buffer.clients(nowMs, minutes);
        for (String client : clients) {
            emit(window, "client", client, buffer.window(nowMs, minutes, null, client), at);
        }
    }

    /** The line goes to the file for the next start, and to the baseline for this run. */
    private void emit(String window, String scope, String name, DsLoginRingBuffer.Counts counts, Instant at) {
        DsLoginStatsLog.emit(window, scope, name, counts, at);
        baseline.add(new DsLoginBaseline.Sample(
                at, window, scope, name, counts.success, counts.user, counts.system, counts.config));
    }
}
