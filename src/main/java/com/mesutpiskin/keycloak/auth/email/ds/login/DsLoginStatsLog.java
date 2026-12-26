package com.mesutpiskin.keycloak.auth.email.ds.login;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import org.jboss.logging.Logger;

/**
 * JSON rollup lines for {@code keycloak.login-stats.log}. No user ids, emails,
 * IPs, or tokens.
 */
public final class DsLoginStatsLog {

    public static final String CATEGORY = "com.mesutpiskin.keycloak.auth.email.ds.login";
    public static final Logger LOG = Logger.getLogger(CATEGORY);

    private static final DateTimeFormatter TS = DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    private DsLoginStatsLog() {
    }

    public static String line(String window, String scope, String name, DsLoginRingBuffer.Counts counts, Instant at) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("ts", TS.format(at.atOffset(ZoneOffset.UTC)));
        fields.put("window", window);
        fields.put("scope", scope);
        fields.put("name", name == null || name.isBlank() ? "all" : name);
        fields.put("success", Integer.toString(counts.success));
        fields.put("system", Integer.toString(counts.system));
        fields.put("config", Integer.toString(counts.config));
        fields.put("user", Integer.toString(counts.user));
        fields.put("noise", Integer.toString(counts.noise));
        fields.put("attempts", Integer.toString(counts.attempts));
        fields.put("login_code_send_fail", Integer.toString(counts.loginCodeSendFail));
        fields.put("fail_ratio", ratio(counts.failRatio()));
        fields.put("user_ratio", ratio(counts.userRatio()));
        return DsLoginJson.object(fields);
    }

    public static void emit(String window, String scope, String name, DsLoginRingBuffer.Counts counts, Instant at) {
        LOG.info(line(window, scope, name, counts, at));
    }

    private static String ratio(double value) {
        return String.format(Locale.ROOT, "%.4f", value);
    }
}
