package com.mesutpiskin.keycloak.auth.email.ds.login;

import java.nio.file.Path;
import java.time.ZoneId;
import java.util.Locale;
import java.util.function.Function;

/**
 * Optional env vars for login stats and Slack alerts. Blank or invalid values
 * keep the defaults. An empty webhook means stats-only mode.
 */
public final class DsLoginStatsConfig {

    public static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    public static final Path DEFAULT_LOG = Path.of("/var/log/ds-errors/keycloak.login-stats.log");

    public final boolean enabled;
    public final String slackWebhook;
    public final int cooldownMin;
    public final int recoveryMin;
    public final int startupGraceHours;
    public final Path logFile;

    public final int ruleAFails;
    public final int ruleAWindowMin;
    public final int ruleBFails;
    public final int ruleBWindowMin;
    public final int ruleCFails;
    public final double ruleCRatio;
    public final int ruleCWindowHours;
    public final int ruleDUserFails;
    public final double ruleDRatio;
    public final double ruleDBaselineMult;
    public final int ruleDWindowHours;
    public final int ruleEAttempts;
    public final double ruleEBaselineSuccess;
    public final int ruleEWindowHours;
    public final double ruleFBaselineSuccess;
    public final int ruleFAttempts;
    public final int ruleFWindowHours;

    DsLoginStatsConfig(
            boolean enabled,
            String slackWebhook,
            int cooldownMin,
            int recoveryMin,
            int startupGraceHours,
            Path logFile,
            int ruleAFails,
            int ruleAWindowMin,
            int ruleBFails,
            int ruleBWindowMin,
            int ruleCFails,
            double ruleCRatio,
            int ruleCWindowHours,
            int ruleDUserFails,
            double ruleDRatio,
            double ruleDBaselineMult,
            int ruleDWindowHours,
            int ruleEAttempts,
            double ruleEBaselineSuccess,
            int ruleEWindowHours,
            double ruleFBaselineSuccess,
            int ruleFAttempts,
            int ruleFWindowHours) {
        this.enabled = enabled;
        this.slackWebhook = slackWebhook == null ? "" : slackWebhook.trim();
        this.cooldownMin = cooldownMin;
        this.recoveryMin = recoveryMin;
        this.startupGraceHours = startupGraceHours;
        this.logFile = logFile == null ? DEFAULT_LOG : logFile;
        this.ruleAFails = ruleAFails;
        this.ruleAWindowMin = ruleAWindowMin;
        this.ruleBFails = ruleBFails;
        this.ruleBWindowMin = ruleBWindowMin;
        this.ruleCFails = ruleCFails;
        this.ruleCRatio = ruleCRatio;
        this.ruleCWindowHours = ruleCWindowHours;
        this.ruleDUserFails = ruleDUserFails;
        this.ruleDRatio = ruleDRatio;
        this.ruleDBaselineMult = ruleDBaselineMult;
        this.ruleDWindowHours = ruleDWindowHours;
        this.ruleEAttempts = ruleEAttempts;
        this.ruleEBaselineSuccess = ruleEBaselineSuccess;
        this.ruleEWindowHours = ruleEWindowHours;
        this.ruleFBaselineSuccess = ruleFBaselineSuccess;
        this.ruleFAttempts = ruleFAttempts;
        this.ruleFWindowHours = ruleFWindowHours;
    }

    public static DsLoginStatsConfig defaults() {
        return fromEnv(key -> null);
    }

    public static DsLoginStatsConfig fromEnv() {
        return fromEnv(System::getenv);
    }

    static DsLoginStatsConfig fromEnv(Function<String, String> env) {
        String webhook = text(env, "DS_LOGIN_ALERT_SLACK_WEBHOOK", "");
        String log = text(env, "DS_LOGIN_STATS_LOG", DEFAULT_LOG.toString());
        return new DsLoginStatsConfig(
                flag(env, "DS_LOGIN_STATS_ENABLED", true),
                webhook,
                integer(env, "DS_LOGIN_ALERT_COOLDOWN_MIN", 60),
                integer(env, "DS_LOGIN_ALERT_RECOVERY_MIN", 30),
                integer(env, "DS_LOGIN_ALERT_STARTUP_GRACE_HOURS", 6),
                Path.of(log),
                integer(env, "DS_LOGIN_ALERT_A_SYSTEM_FAILS", 3),
                integer(env, "DS_LOGIN_ALERT_A_WINDOW_MIN", 60),
                integer(env, "DS_LOGIN_ALERT_B_SEND_FAILS", 2),
                integer(env, "DS_LOGIN_ALERT_B_WINDOW_MIN", 30),
                integer(env, "DS_LOGIN_ALERT_C_FAILS", 5),
                decimal(env, "DS_LOGIN_ALERT_C_RATIO", 0.30),
                integer(env, "DS_LOGIN_ALERT_C_WINDOW_HOURS", 6),
                integer(env, "DS_LOGIN_ALERT_D_USER_FAILS", 10),
                decimal(env, "DS_LOGIN_ALERT_D_RATIO", 0.60),
                decimal(env, "DS_LOGIN_ALERT_D_BASELINE_MULT", 3.0),
                integer(env, "DS_LOGIN_ALERT_D_WINDOW_HOURS", 6),
                integer(env, "DS_LOGIN_ALERT_E_ATTEMPTS", 5),
                decimal(env, "DS_LOGIN_ALERT_E_BASELINE_SUCCESS", 3.0),
                integer(env, "DS_LOGIN_ALERT_E_WINDOW_HOURS", 6),
                decimal(env, "DS_LOGIN_ALERT_F_BASELINE_SUCCESS", 3.0),
                integer(env, "DS_LOGIN_ALERT_F_ATTEMPTS", 2),
                integer(env, "DS_LOGIN_ALERT_F_WINDOW_HOURS", 24));
    }

    public boolean slackEnabled() {
        return slackWebhook != null && !slackWebhook.isBlank();
    }

    DsLoginStatsConfig withLogFile(Path path) {
        return new DsLoginStatsConfig(
                enabled, slackWebhook, cooldownMin, recoveryMin, startupGraceHours, path,
                ruleAFails, ruleAWindowMin, ruleBFails, ruleBWindowMin, ruleCFails, ruleCRatio,
                ruleCWindowHours, ruleDUserFails, ruleDRatio, ruleDBaselineMult, ruleDWindowHours,
                ruleEAttempts, ruleEBaselineSuccess, ruleEWindowHours, ruleFBaselineSuccess,
                ruleFAttempts, ruleFWindowHours);
    }

    DsLoginStatsConfig withWebhook(String webhook) {
        return new DsLoginStatsConfig(
                enabled, webhook, cooldownMin, recoveryMin, startupGraceHours, logFile,
                ruleAFails, ruleAWindowMin, ruleBFails, ruleBWindowMin, ruleCFails, ruleCRatio,
                ruleCWindowHours, ruleDUserFails, ruleDRatio, ruleDBaselineMult, ruleDWindowHours,
                ruleEAttempts, ruleEBaselineSuccess, ruleEWindowHours, ruleFBaselineSuccess,
                ruleFAttempts, ruleFWindowHours);
    }

    DsLoginStatsConfig withGraceHours(int hours) {
        return new DsLoginStatsConfig(
                enabled, slackWebhook, cooldownMin, recoveryMin, hours, logFile,
                ruleAFails, ruleAWindowMin, ruleBFails, ruleBWindowMin, ruleCFails, ruleCRatio,
                ruleCWindowHours, ruleDUserFails, ruleDRatio, ruleDBaselineMult, ruleDWindowHours,
                ruleEAttempts, ruleEBaselineSuccess, ruleEWindowHours, ruleFBaselineSuccess,
                ruleFAttempts, ruleFWindowHours);
    }

    private static boolean flag(Function<String, String> env, String key, boolean fallback) {
        String raw = text(env, key, "");
        if (raw.isBlank()) {
            return fallback;
        }
        String value = raw.toLowerCase(Locale.ROOT);
        if ("false".equals(value) || "0".equals(value) || "no".equals(value) || "off".equals(value)) {
            return false;
        }
        if ("true".equals(value) || "1".equals(value) || "yes".equals(value) || "on".equals(value)) {
            return true;
        }
        return fallback;
    }

    private static int integer(Function<String, String> env, String key, int fallback) {
        String raw = text(env, key, "");
        if (raw.isBlank()) {
            return fallback;
        }
        try {
            int value = Integer.parseInt(raw);
            return value > 0 ? value : fallback;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static double decimal(Function<String, String> env, String key, double fallback) {
        String raw = text(env, key, "");
        if (raw.isBlank()) {
            return fallback;
        }
        try {
            double value = Double.parseDouble(raw);
            return value > 0 ? value : fallback;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static String text(Function<String, String> env, String key, String fallback) {
        String value = env.apply(key);
        if (value == null) {
            return fallback;
        }
        return value.trim();
    }
}
