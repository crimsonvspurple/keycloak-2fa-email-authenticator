package com.mesutpiskin.keycloak.auth.email.ds;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;

import jakarta.ws.rs.core.MultivaluedMap;

import org.jboss.logging.Logger;
import org.keycloak.authentication.AuthenticationFlowContext;
import org.keycloak.models.UserModel;
import org.keycloak.sessions.AuthenticationSessionModel;

import com.mesutpiskin.keycloak.auth.email.ds.login.DsLoginStats;

/**
 * One-time codes and same-browser links. Keycloak checks them. Notifier only delivers the text.
 * The link continues the authentication session that is already open in this browser.
 */
final class DsAuthCodes {

    /**
     * Name on code emails and other account copy. Not the WordPress site
     * (DobberSports) and not one client's former product name.
     */
    public static final String ACCOUNT_NAME = "Dobber Account";

    static final String CODE_HASH = "ds.code";
    static final String MAGIC_HASH = "ds.magic";
    static final String EXPIRES = "ds.exp";
    static final String ATTEMPTS = "ds.attempts";
    static final String SENT_AT = "ds.sent";
    static final long TTL_MS = 10 * 60 * 1000L;
    static final int MAX_ATTEMPTS = 5;
    static final int RESEND_SECONDS = 120;

    private static final Logger LOG = Logger.getLogger(DsAuthCodes.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private DsAuthCodes() {
    }

    static boolean send(AuthenticationFlowContext context, String kind, String subject, String intro) {
        UserModel user = context.getUser();
        if (user == null || user.getEmail() == null || user.getEmail().isBlank()) {
            return false;
        }
        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        byte[] magicBytes = new byte[32];
        RANDOM.nextBytes(magicBytes);
        String magic = Base64.getUrlEncoder().withoutPadding().encodeToString(magicBytes);
        URI action = context.getActionUrl(context.generateAccessCode());
        String link = action.toString() + "&magic=" + magic;
        Mail mail = mail(intro, code, link);
        if (!post(kind, user.getEmail(), subject, mail.text(), mail.html())) {
            return false;
        }
        AuthenticationSessionModel session = context.getAuthenticationSession();
        long now = System.currentTimeMillis();
        session.setAuthNote(CODE_HASH, hex(sha256(code)));
        session.setAuthNote(MAGIC_HASH, hex(sha256(magic)));
        session.setAuthNote(EXPIRES, Long.toString(now + TTL_MS));
        session.setAuthNote(ATTEMPTS, "0");
        session.setAuthNote(SENT_AT, Long.toString(now));
        return true;
    }

    static boolean hasMagic(AuthenticationFlowContext context) {
        String magic = context.getHttpRequest().getUri().getQueryParameters().getFirst("magic");
        return magic != null && !magic.isBlank();
    }

    static boolean magicMatches(AuthenticationFlowContext context) {
        String magic = context.getHttpRequest().getUri().getQueryParameters().getFirst("magic");
        if (magic == null || magic.isBlank()) {
            return false;
        }
        if (!fresh(context)) {
            return false;
        }
        boolean ok = constantEquals(context.getAuthenticationSession().getAuthNote(MAGIC_HASH), hex(sha256(magic)));
        if (ok) {
            clear(context);
        }
        return ok;
    }

    /**
     * @return null when the code is accepted. The caller completes the step.
     */
    static String rejectCode(AuthenticationFlowContext context, String submitted) {
        String code = submitted == null ? "" : submitted.trim().replace(" ", "");
        if (!fresh(context)) {
            clear(context);
            reportCodeRejected();
            return "That code expired. Email a new one.";
        }
        int attempts = attempts(context) + 1;
        context.getAuthenticationSession().setAuthNote(ATTEMPTS, Integer.toString(attempts));
        boolean ok = code.matches("\\d{6}")
                && constantEquals(context.getAuthenticationSession().getAuthNote(CODE_HASH), hex(sha256(code)));
        if (ok) {
            // The caller clears the notes after any extra checks, such as an optional password.
            return null;
        }
        reportCodeRejected();
        if (attempts >= MAX_ATTEMPTS) {
            clear(context);
            return "Too many tries. Email a new code.";
        }
        return "That code is wrong.";
    }

    static String formValue(AuthenticationFlowContext context, String name) {
        MultivaluedMap<String, String> form = context.getHttpRequest().getDecodedFormParameters();
        String value = form.getFirst(name);
        return value == null ? "" : value;
    }

    static boolean pressed(AuthenticationFlowContext context, String name) {
        return context.getHttpRequest().getDecodedFormParameters().containsKey(name);
    }

    /** Seconds until another code may be emailed. Zero means the resend button is open. */
    static int resendWaitSeconds(AuthenticationFlowContext context) {
        String raw = context.getAuthenticationSession().getAuthNote(SENT_AT);
        if (raw == null) {
            return 0;
        }
        try {
            return waitSeconds(Long.parseLong(raw), System.currentTimeMillis());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    static int waitSeconds(long sentAtMillis, long nowMillis) {
        long remainMs = sentAtMillis + RESEND_SECONDS * 1000L - nowMillis;
        if (remainMs <= 0) {
            return 0;
        }
        int seconds = (int) ((remainMs + 999L) / 1000L);
        return Math.min(RESEND_SECONDS, seconds);
    }

    private static boolean fresh(AuthenticationFlowContext context) {
        String exp = context.getAuthenticationSession().getAuthNote(EXPIRES);
        String hash = context.getAuthenticationSession().getAuthNote(CODE_HASH);
        if (exp == null || hash == null) {
            return false;
        }
        try {
            return System.currentTimeMillis() <= Long.parseLong(exp);
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    private static int attempts(AuthenticationFlowContext context) {
        try {
            return Integer.parseInt(context.getAuthenticationSession().getAuthNote(ATTEMPTS));
        } catch (Exception ex) {
            return 0;
        }
    }

    static void clear(AuthenticationFlowContext context) {
        AuthenticationSessionModel session = context.getAuthenticationSession();
        session.removeAuthNote(CODE_HASH);
        session.removeAuthNote(MAGIC_HASH);
        session.removeAuthNote(EXPIRES);
        session.removeAuthNote(ATTEMPTS);
    }

    /** Plain text keeps the whole URL on its own line. HTML is the message people see. */
    static Mail mail(String intro, String code, String link) {
        String text = intro + "\n\n"
                + "Your code is " + code + ".\n"
                + "It expires in 10 minutes.\n\n"
                + "Or open this link in the same browser:\n"
                + link + "\n";
        String html = """
                <!DOCTYPE html>
                <html>
                <body style="margin:0;background:#f3f6fb;font-family:Arial,Helvetica,sans-serif;color:#0f172a;">
                  <table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="background:#f3f6fb;padding:32px 16px;">
                    <tr><td align="center">
                      <table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="max-width:480px;background:#ffffff;border:1px solid #d7e0ea;border-radius:12px;">
                        <tr><td style="padding:32px;">
                          <p style="margin:0 0 8px;font-size:12px;letter-spacing:.08em;text-transform:uppercase;color:#64748b;">{{brand}}</p>
                          <p style="margin:0 0 24px;font-size:16px;line-height:1.5;">{{intro}}</p>
                          <p style="margin:0 0 8px;font-size:13px;color:#64748b;">Your code</p>
                          <p style="margin:0 0 24px;font-size:32px;letter-spacing:6px;font-weight:700;">{{code}}</p>
                          <a href="{{link}}" style="display:inline-block;background:#1d4ed8;color:#ffffff;text-decoration:none;padding:12px 20px;border-radius:8px;font-weight:700;">Sign in</a>
                          <p style="margin:24px 0 0;font-size:13px;line-height:1.5;color:#64748b;">It expires in 10 minutes. Open the button in the same browser where you started.</p>
                        </td></tr>
                      </table>
                    </td></tr>
                  </table>
                </body>
                </html>
                """.replace("{{brand}}", escape(ACCOUNT_NAME))
                .replace("{{intro}}", escape(intro))
                .replace("{{code}}", escape(code))
                .replace("{{link}}", escape(link));
        return new Mail(text, html);
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    static final class Mail {
        final String text;
        final String html;

        Mail(String text, String html) {
            this.text = text;
            this.html = html;
        }

        String text() {
            return text;
        }

        String html() {
            return html;
        }
    }

    private static boolean post(String kind, String to, String subject, String text, String html) {
        String url = System.getenv("DS_NOTIFIER_MAIL_URL");
        String token = System.getenv("MAIL_BRIDGE_TOKEN");
        if (url == null || url.isBlank() || token == null || token.isBlank()) {
            LOG.warn("Notifier mail is not configured");
            reportSend(kind, false, 0);
            return false;
        }
        String body = "{\"kind\":" + json(kind)
                + ",\"to\":" + json(to)
                + ",\"subject\":" + json(subject)
                + ",\"text\":" + json(text)
                + ",\"html\":" + json(html) + "}";
        HttpRequest request = HttpRequest.newBuilder(URI.create(url.trim()))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header("X-Ds-Mail-Token", token.trim())
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        try {
            HttpResponse<Void> response = HTTP.send(request, HttpResponse.BodyHandlers.discarding());
            int status = response.statusCode();
            if (status / 100 != 2) {
                LOG.warnf("Notifier mail failed status=%d", status);
                reportSend(kind, false, status);
                return false;
            }
            reportSend(kind, true, status);
            return true;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            LOG.warn("Notifier mail interrupted");
            reportSend(kind, false, -1);
            return false;
        } catch (Exception ex) {
            LOG.warn("Notifier mail failed");
            reportSend(kind, false, -1);
            return false;
        }
    }

    private static void reportSend(String kind, boolean success, int status) {
        try {
            DsLoginStats.emailSend(kind, success, status);
        } catch (RuntimeException ignored) {
            // Stats must never change whether a code was sent.
        }
    }

    private static void reportCodeRejected() {
        try {
            DsLoginStats.emailCodeRejected();
        } catch (RuntimeException ignored) {
            // Stats must never change the code check.
        }
    }

    private static String json(String value) {
        StringBuilder out = new StringBuilder(value.length() + 2);
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
        return out.toString();
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            out.append(String.format("%02x", b));
        }
        return out.toString();
    }

    private static boolean constantEquals(String left, String right) {
        if (left == null || right == null) {
            return false;
        }
        return MessageDigest.isEqual(left.getBytes(StandardCharsets.UTF_8), right.getBytes(StandardCharsets.UTF_8));
    }
}
