package com.mesutpiskin.keycloak.auth.email.ds.login;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Rules A–F with a per-rule cooldown and a recovery message after the
 * condition stays clear. Rules E and F wait through the startup grace.
 */
public final class DsLoginAlertRules {

    public record Alert(String rule, String scope, String text, boolean recovery) {
    }

    private static final class State {
        boolean firing;
        long lastFireMs;
        long clearSinceMs;
    }

    private final DsLoginStatsConfig config;
    private final Map<String, State> states = new HashMap<>();

    public DsLoginAlertRules(DsLoginStatsConfig config) {
        this.config = config;
    }

    public List<Alert> evaluate(
            Instant now,
            Instant startedAt,
            DsLoginRingBuffer buffer,
            DsLoginBaseline baseline) {
        List<Alert> alerts = new ArrayList<>();
        long nowMs = now.toEpochMilli();
        evaluateA(now, nowMs, buffer, alerts);
        evaluateB(now, nowMs, buffer, alerts);
        evaluateC(now, nowMs, buffer, alerts);
        evaluateD(now, nowMs, buffer, baseline, alerts);
        boolean grace = startedAt != null
                && nowMs < startedAt.toEpochMilli() + config.startupGraceHours * 3_600_000L;
        if (!grace) {
            evaluateE(now, nowMs, buffer, baseline, alerts);
            evaluateF(now, nowMs, buffer, baseline, alerts);
        } else {
            clearQuiet("E", nowMs, alerts);
            clearQuiet("F", nowMs, alerts);
        }
        return alerts;
    }

    private void evaluateA(Instant now, long nowMs, DsLoginRingBuffer buffer, List<Alert> alerts) {
        DsLoginRingBuffer.Counts all = buffer.window(nowMs, config.ruleAWindowMin);
        consider("A", "all", all.system >= config.ruleAFails, nowMs, alerts,
                "Keycloak system login failures: " + all.system + " in " + config.ruleAWindowMin
                        + "m (threshold " + config.ruleAFails + ")");
        for (String provider : buffer.providers(nowMs, config.ruleAWindowMin)) {
            DsLoginRingBuffer.Counts counts = buffer.window(nowMs, config.ruleAWindowMin, provider, null);
            consider("A", "provider:" + provider, counts.system >= config.ruleAFails, nowMs, alerts,
                    "Keycloak system login failures for " + provider + ": " + counts.system + " in "
                            + config.ruleAWindowMin + "m (threshold " + config.ruleAFails + ")");
        }
    }

    private void evaluateB(Instant now, long nowMs, DsLoginRingBuffer buffer, List<Alert> alerts) {
        DsLoginRingBuffer.Counts all = buffer.window(nowMs, config.ruleBWindowMin);
        consider("B", "login-code", all.loginCodeSendFail >= config.ruleBFails, nowMs, alerts,
                "Keycloak login-code email send failed " + all.loginCodeSendFail + " times in "
                        + config.ruleBWindowMin + "m (threshold " + config.ruleBFails + ")");
    }

    private void evaluateC(Instant now, long nowMs, DsLoginRingBuffer buffer, List<Alert> alerts) {
        int minutes = config.ruleCWindowHours * 60;
        DsLoginRingBuffer.Counts all = buffer.window(nowMs, minutes);
        boolean fire = all.alertFails() >= config.ruleCFails && all.failRatio() >= config.ruleCRatio;
        consider("C", "all", fire, nowMs, alerts,
                "Keycloak 6h login failure ratio " + pct(all.failRatio()) + " with " + all.alertFails()
                        + " system/config failures (threshold " + config.ruleCFails + " and "
                        + pct(config.ruleCRatio) + ")");
    }

    private void evaluateD(
            Instant now,
            long nowMs,
            DsLoginRingBuffer buffer,
            DsLoginBaseline baseline,
            List<Alert> alerts) {
        int minutes = config.ruleDWindowHours * 60;
        DsLoginRingBuffer.Counts all = buffer.window(nowMs, minutes);
        double avg = baseline.sameWindowAverage(now, config.ruleDWindowHours, "all", "all", "user");
        boolean fire = all.user >= config.ruleDUserFails
                && all.userRatio() >= config.ruleDRatio
                && !Double.isNaN(avg)
                && all.user >= config.ruleDBaselineMult * avg;
        consider("D", "all", fire, nowMs, alerts,
                "Keycloak user login failures spiked: " + all.user + " in " + config.ruleDWindowHours
                        + "h, ratio " + pct(all.userRatio()) + ", baseline " + fmt(avg));
    }

    private void evaluateE(
            Instant now,
            long nowMs,
            DsLoginRingBuffer buffer,
            DsLoginBaseline baseline,
            List<Alert> alerts) {
        int minutes = config.ruleEWindowHours * 60;
        DsLoginRingBuffer.Counts all = buffer.window(nowMs, minutes);
        double avg = baseline.sameWindowAverage(now, config.ruleEWindowHours, "all", "all", "success");
        boolean fire = all.success == 0
                && all.attempts >= config.ruleEAttempts
                && !Double.isNaN(avg)
                && avg >= config.ruleEBaselineSuccess;
        consider("E", "all", fire, nowMs, alerts,
                "Keycloak logins stopped: 0 successes in " + config.ruleEWindowHours + "h, "
                        + all.attempts + " attempts, baseline " + fmt(avg));
    }

    private void evaluateF(
            Instant now,
            long nowMs,
            DsLoginRingBuffer buffer,
            DsLoginBaseline baseline,
            List<Alert> alerts) {
        int minutes = config.ruleFWindowHours * 60;
        Set<String> providers = new HashSet<>(buffer.providers(nowMs, minutes));
        providers.addAll(List.of("password", "google", "apple", "x", "facebook", "linkedin", "dobbersports", "email-code"));
        for (String provider : providers) {
            DsLoginRingBuffer.Counts counts = buffer.window(nowMs, minutes, provider, null);
            double avg = baseline.sameWindowAverage(now, config.ruleFWindowHours, "provider", provider, "success");
            int fails = counts.system + counts.config + counts.user;
            boolean fire = counts.success == 0
                    && (fails >= config.ruleFAttempts || counts.attempts >= config.ruleFAttempts)
                    && !Double.isNaN(avg)
                    && avg >= config.ruleFBaselineSuccess;
            consider("F", "provider:" + provider, fire, nowMs, alerts,
                    "Keycloak provider " + provider + " silent: 0 successes in " + config.ruleFWindowHours
                            + "h, " + Math.max(fails, counts.attempts) + " failures/attempts, baseline " + fmt(avg));
        }
    }

    private void consider(String rule, String scope, boolean condition, long nowMs, List<Alert> alerts, String text) {
        String key = rule + "|" + scope;
        State state = states.computeIfAbsent(key, ignored -> new State());
        if (condition) {
            state.clearSinceMs = 0;
            boolean cooled = state.lastFireMs == 0 || nowMs - state.lastFireMs >= config.cooldownMin * 60_000L;
            if (cooled) {
                state.firing = true;
                state.lastFireMs = nowMs;
                alerts.add(new Alert(rule, scope, text, false));
            } else {
                state.firing = true;
            }
            return;
        }
        if (!state.firing) {
            return;
        }
        if (state.clearSinceMs == 0) {
            state.clearSinceMs = nowMs;
            return;
        }
        if (nowMs - state.clearSinceMs >= config.recoveryMin * 60_000L) {
            state.firing = false;
            state.clearSinceMs = 0;
            alerts.add(new Alert(rule, scope, "Recovered: " + text, true));
        }
    }

    private void clearQuiet(String rule, long nowMs, List<Alert> alerts) {
        // During startup grace, E/F conditions are not evaluated.
    }

    private static String pct(double value) {
        return String.format(java.util.Locale.ROOT, "%.0f%%", value * 100.0);
    }

    private static String fmt(double value) {
        if (Double.isNaN(value)) {
            return "n/a";
        }
        return String.format(java.util.Locale.ROOT, "%.1f", value);
    }
}
