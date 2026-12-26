package com.mesutpiskin.keycloak.auth.email.ds.login;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.keycloak.events.Event;
import org.keycloak.events.EventType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DsLoginStatsTest {

    @TempDir
    Path temp;

    @Test
    void ringBufferExpiresCountsOlderThanTwentySixHours() {
        DsLoginRingBuffer buffer = new DsLoginRingBuffer();
        long start = Instant.parse("2026-12-20T00:00:00Z").toEpochMilli();
        buffer.add(start, success("google", "gp-web"));
        buffer.add(start + 60_000L, system("google", "gp-web"));
        assertEquals(1, buffer.window(start + 60_000L, 10).success);
        assertEquals(1, buffer.window(start + 60_000L, 10).system);

        long later = start + (26L * 60 + 1) * 60_000L;
        buffer.add(later, success("password", "dn-web"));
        DsLoginRingBuffer.Counts now = buffer.window(later, 26 * 60);
        assertEquals(1, now.success);
        assertEquals(0, now.system);
        DsLoginRingBuffer.Counts recent = buffer.window(later, 5);
        assertEquals(1, recent.success);
        assertEquals(0, buffer.window(later, 5, "google", null).success);
    }

    @Test
    void baselineParsesHourlyJsonAndQuarkusEnvelopes() throws Exception {
        Path log = temp.resolve("keycloak.login-stats.log");
        String hourly = DsLoginStatsLog.line("1h", "all", "all", counts(4, 1, 0, 2, 9),
                Instant.parse("2026-12-19T10:00:00Z"));
        String envelope = "{\"timestamp\":\"2026-12-19T10:00:00Z\",\"level\":\"INFO\",\"message\":"
                + DsLoginJson.quote(hourly) + "}";
        String provider = DsLoginStatsLog.line("1h", "provider", "google", counts(3, 0, 0, 0, 1),
                Instant.parse("2026-12-19T10:00:00Z"));
        Files.writeString(log, hourly + "\n" + envelope + "\n" + provider + "\n"
                + DsLoginStatsLog.line("24h", "all", "all", counts(10, 0, 0, 0, 0), Instant.parse("2026-12-19T10:00:00Z"))
                + "\n", StandardCharsets.UTF_8);

        DsLoginBaseline baseline = new DsLoginBaseline();
        baseline.load(log);
        assertEquals(3, baseline.sampleCount());
        Instant now = Instant.parse("2026-12-20T12:00:00Z");
        // The samples are from the previous day inside a 24h look-back that ends at 12:00.
        double avg = baseline.sameWindowAverage(now, 24, "all", "all", "success");
        assertTrue(avg >= 4.0);
    }

    @Test
    void ruleAFiresOnThreeSystemFailuresAndHonoursCooldownAndRecovery() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-22T12:00:00Z"));
        DsLoginStats stats = stats(clock, DsLoginStatsConfig.defaults().withGraceHours(0));
        for (int i = 0; i < 3; i++) {
            stats.accept(system("google", "gp-web"), clock.millis());
        }
        List<DsLoginAlertRules.Alert> first = stats.evaluate();
        assertTrue(fired(first, "A", "all"));
        assertTrue(fired(first, "A", "provider:google"));

        clock.plusMinutes(10);
        assertFalse(fired(stats.evaluate(), "A", "all"));

        clock.plusMinutes(51);
        stats.accept(system("google", "gp-web"), clock.millis());
        stats.accept(system("google", "gp-web"), clock.millis());
        stats.accept(system("google", "gp-web"), clock.millis());
        assertTrue(fired(stats.evaluate(), "A", "all"));

        clock.plusMinutes(61);
        assertTrue(stats.evaluate().isEmpty() || !fired(stats.evaluate(), "A", "all"));
        clock.plusMinutes(30);
        assertTrue(recovered(stats.evaluate(), "A", "all"));
    }

    @Test
    void ruleBFiresOnTwoFailedLoginCodeSends() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-22T18:00:00Z"));
        DsLoginStats stats = stats(clock, DsLoginStatsConfig.defaults().withGraceHours(0));
        stats.acceptSend("login-code", false, 500, clock.millis());
        assertFalse(fired(stats.evaluate(), "B", "login-code"));
        stats.acceptSend("login-code", false, 400, clock.millis());
        assertTrue(fired(stats.evaluate(), "B", "login-code"));
        stats.acceptSend("password-reset", false, 500, clock.millis());
        clock.plusMinutes(5);
        assertFalse(fired(stats.evaluate(), "B", "login-code"));
    }

    @Test
    void ruleCNeedsFiveFailuresAndThirtyPercent() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-22T12:00:00Z"));
        DsLoginStats stats = stats(clock, DsLoginStatsConfig.defaults().withGraceHours(0));
        for (int i = 0; i < 10; i++) {
            stats.accept(success("password", "gp-web"), clock.millis());
        }
        for (int i = 0; i < 4; i++) {
            stats.accept(system("password", "gp-web"), clock.millis());
        }
        assertFalse(fired(stats.evaluate(), "C", "all"));
        stats.accept(system("password", "gp-web"), clock.millis());
        // 5 fails / 15 = 0.33
        assertTrue(fired(stats.evaluate(), "C", "all"));
    }

    @Test
    void ruleCDoesNotFireWhenRatioIsLow() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-22T12:00:00Z"));
        DsLoginStats stats = stats(clock, DsLoginStatsConfig.defaults().withGraceHours(0));
        for (int i = 0; i < 20; i++) {
            stats.accept(success("password", "gp-web"), clock.millis());
        }
        for (int i = 0; i < 5; i++) {
            stats.accept(system("password", "gp-web"), clock.millis());
        }
        assertFalse(fired(stats.evaluate(), "C", "all"));
    }

    @Test
    void ruleDNeedsBaselineSpike() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-22T12:00:00Z"));
        DsLoginStats stats = stats(clock, DsLoginStatsConfig.defaults().withGraceHours(0));
        seedWindow(stats, clock.instant(), 7, 4, 2);
        for (int i = 0; i < 4; i++) {
            stats.accept(success("password", "gp-web"), clock.millis());
        }
        for (int i = 0; i < 10; i++) {
            stats.accept(user(), clock.millis());
        }
        // 10 user / 14 = 0.71, baseline user avg is 2, 3x = 6
        assertTrue(fired(stats.evaluate(), "D", "all"));
    }

    @Test
    void ruleDDoesNotFireWithoutHistory() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-22T12:00:00Z"));
        DsLoginStats stats = stats(clock, DsLoginStatsConfig.defaults().withGraceHours(0));
        for (int i = 0; i < 10; i++) {
            stats.accept(user(), clock.millis());
        }
        assertFalse(fired(stats.evaluate(), "D", "all"));
    }

    @Test
    void rulesEAndFWaitThroughStartupGrace() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-22T12:00:00Z"));
        DsLoginStats stats = stats(clock, DsLoginStatsConfig.defaults());
        seedWindow(stats, clock.instant(), 7, 6, 0);
        seedProviderHourly(stats, clock.instant(), 7, "google", 4);
        for (int i = 0; i < 5; i++) {
            stats.accept(user(), clock.millis());
        }
        stats.accept(system("google", "gp-web"), clock.millis());
        stats.accept(system("google", "gp-web"), clock.millis());
        var duringGrace = stats.evaluate();
        assertFalse(fired(duringGrace, "E", "all"));
        assertFalse(fired(duringGrace, "F", "provider:google"));

        clock.plusHours(6);
        seedWindow(stats, clock.instant(), 7, 6, 0);
        seedProviderHourly(stats, clock.instant(), 7, "google", 4);
        for (int i = 0; i < 5; i++) {
            stats.accept(user(), clock.millis());
        }
        stats.accept(system("google", "gp-web"), clock.millis());
        stats.accept(system("google", "gp-web"), clock.millis());
        var alerts = stats.evaluate();
        assertTrue(fired(alerts, "E", "all"));
        assertTrue(fired(alerts, "F", "provider:google"));
    }

    @Test
    void crawlerAndProbeReplayRaisesNoAlerts() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-24T08:00:00Z"));
        DsLoginStats stats = stats(clock, DsLoginStatsConfig.defaults().withGraceHours(0));
        seedWindow(stats, clock.instant(), 7, 3, 1);
        Instant end = Instant.parse("2026-12-26T20:00:00Z");
        int n = 0;
        while (clock.instant().isBefore(end)) {
            stats.accept(DsLoginClassifier.classify(event("IDENTITY_PROVIDER_LOGIN_ERROR", "cookie_not_found",
                    "gp-web", "google", null)), clock.millis());
            stats.accept(DsLoginClassifier.classify(event("LOGIN_ERROR", "invalid_redirect_uri",
                    "gp-web", null, "https://golem.com/callback")), clock.millis());
            stats.accept(DsLoginClassifier.classify(event("LOGIN_ERROR", "client_not_found",
                    "not-a-client", null, null)), clock.millis());
            stats.accept(DsLoginClassifier.classify(event("LOGIN_ERROR", "invalid_request",
                    "gp-web", null, null)), clock.millis());
            stats.accept(DsLoginClassifier.classify(event("LOGOUT_ERROR", "invalid_redirect_uri",
                    "gp-web", null, "https://golem.com")), clock.millis());
            if (n % 12 == 0) {
                stats.accept(success("password", "gp-web"), clock.millis());
            }
            List<DsLoginAlertRules.Alert> alerts = stats.evaluate();
            assertTrue(alerts.stream().noneMatch(alert -> !alert.recovery()),
                    "unexpected alert at " + clock.instant() + " " + alerts);
            clock.plusMinutes(15);
            n++;
        }
        DsLoginRingBuffer.Counts day = stats.buffer().window(clock.millis(), 24 * 60);
        assertTrue(day.noise > 0);
        assertEquals(0, day.system);
        assertEquals(0, day.config);
    }

    @Test
    void emailCodeSendBurstFromDecemberFiresRuleB() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-22T21:10:00Z"));
        DsLoginStats stats = stats(clock, DsLoginStatsConfig.defaults().withGraceHours(0));
        stats.acceptSend("login-code", false, 400, clock.millis());
        clock.plusMinutes(2);
        stats.acceptSend("login-code", false, 400, clock.millis());
        clock.plusMinutes(2);
        stats.acceptSend("login-code", false, 500, clock.millis());
        assertTrue(fired(stats.evaluate(), "B", "login-code"));
    }

    @Test
    void listenerRecordNeverThrowsOnABadEvent() {
        DsLoginStats.record(null);
        DsLoginStats.emailSend(null, false, 500);
        DsLoginStats.emailCodeRejected();
        Event event = new Event();
        event.setType(EventType.LOGIN);
        DsLoginStats.record(event);
    }

    private DsLoginStats stats(MutableClock clock, DsLoginStatsConfig config) {
        return new DsLoginStats(config.withLogFile(temp.resolve("stats.log")).withWebhook(""), clock,
                new DsLoginSlackAlert(""));
    }

    private static void seedWindow(DsLoginStats stats, Instant now, int days, int success, int user) {
        ZonedDateTime end = now.atZone(DsLoginStatsConfig.ZONE);
        for (int day = 1; day <= days; day++) {
            Instant ts = end.minusDays(day).minusHours(2).toInstant();
            stats.baseline().add(new DsLoginBaseline.Sample(ts, "1h", "all", "all", success, user, 0, 0));
        }
    }

    private static void seedProviderHourly(DsLoginStats stats, Instant now, int days, String provider, int success) {
        ZonedDateTime end = now.atZone(DsLoginStatsConfig.ZONE);
        for (int day = 1; day <= days; day++) {
            Instant ts = end.minusDays(day).minusHours(2).toInstant();
            stats.baseline().add(new DsLoginBaseline.Sample(ts, "1h", "provider", provider, success, 0, 0, 0));
        }
    }

    private static boolean fired(List<DsLoginAlertRules.Alert> alerts, String rule, String scope) {
        return alerts.stream().anyMatch(alert -> rule.equals(alert.rule()) && scope.equals(alert.scope()) && !alert.recovery());
    }

    private static boolean recovered(List<DsLoginAlertRules.Alert> alerts, String rule, String scope) {
        return alerts.stream().anyMatch(alert -> rule.equals(alert.rule()) && scope.equals(alert.scope()) && alert.recovery());
    }

    private static DsLoginClassifier.Result success(String provider, String client) {
        return new DsLoginClassifier.Result(DsLoginClassifier.Bucket.SUCCESS, provider, client, "login");
    }

    private static DsLoginClassifier.Result system(String provider, String client) {
        return new DsLoginClassifier.Result(DsLoginClassifier.Bucket.SYSTEM, provider, client, "identity_provider_error");
    }

    private static DsLoginClassifier.Result user() {
        return new DsLoginClassifier.Result(DsLoginClassifier.Bucket.USER, "password", "gp-web", "invalid_user_credentials");
    }

    private static DsLoginRingBuffer.Counts counts(int success, int system, int config, int user, int noise) {
        DsLoginRingBuffer.Counts counts = new DsLoginRingBuffer.Counts();
        counts.success = success;
        counts.system = system;
        counts.config = config;
        counts.user = user;
        counts.noise = noise;
        counts.attempts = success + system + config + user;
        return counts;
    }

    private static Event event(String type, String error, String client, String provider, String redirect) {
        Event event = new Event();
        event.setType(EventType.valueOf(type));
        event.setError(error);
        event.setClientId(client);
        if (provider != null || redirect != null) {
            java.util.Map<String, String> details = new java.util.HashMap<>();
            if (provider != null) {
                details.put("identity_provider", provider);
            }
            if (redirect != null) {
                details.put("redirect_uri", redirect);
            }
            event.setDetails(details);
        }
        return event;
    }

    static final class MutableClock extends Clock {
        private Instant instant;

        MutableClock(Instant instant) {
            this.instant = instant;
        }

        void plusMinutes(int minutes) {
            instant = instant.plusSeconds(minutes * 60L);
        }

        void plusHours(int hours) {
            instant = instant.plusSeconds(hours * 3600L);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
