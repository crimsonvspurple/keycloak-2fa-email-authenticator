package com.mesutpiskin.keycloak.auth.email.ds.login;

import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.keycloak.events.Event;

/**
 * Sorts a Keycloak event or an email-code send into the login-stats buckets.
 * Noise never enters the alert ratios. Success is {@code LOGIN} only, so a
 * social sign-in is not counted again from {@code IDENTITY_PROVIDER_LOGIN}.
 */
public final class DsLoginClassifier {

    public enum Bucket {
        SUCCESS,
        SYSTEM,
        CONFIG,
        USER,
        NOISE,
        IGNORE
    }

    public record Input(
            String type,
            String error,
            String clientId,
            String provider,
            String redirectUri,
            boolean upstreamCall) {
    }

    public record Result(Bucket bucket, String provider, String client, String reason) {
        public boolean counted() {
            return bucket != Bucket.IGNORE;
        }
    }

    static final Set<String> KNOWN_CLIENTS = Set.of(
            "gp-web",
            "dn-web",
            "geek-web",
            "ds-web",
            "ds-internal",
            "account",
            "account-console");

    static final Set<String> DOBBER_DOMAINS = Set.of(
            "dobbersports.com",
            "fantasyhockeygeek.com",
            "dobbernomics.com",
            "goaliepost.com");

    private static final Set<String> USER_ERRORS = Set.of(
            "invalid_user_credentials",
            "user_temporarily_disabled",
            "user_disabled",
            "not_allowed",
            "invalid_code");

    private static final Set<String> NOISE_ERRORS = Set.of(
            "cookie_not_found",
            "invalid_request",
            "expired_code",
            "session_expired",
            "already_logged_in",
            "invalid_token",
            "invalid_token_type",
            "user_session_not_found",
            "invalid_authentication_session",
            "rejected_by_user",
            "access_denied",
            "consent_denied");

    private static final Set<String> SYSTEM_ERRORS = Set.of(
            "identity_provider_error",
            "identity_provider_login_failure",
            "email_send_failed",
            "invalid_client",
            "invalid_client_credentials",
            "invalid_client_metadata");

    private DsLoginClassifier() {
    }

    public static Result classify(Event event) {
        if (event == null || event.getType() == null) {
            return ignore();
        }
        Map<String, String> details = event.getDetails();
        String provider = details == null ? null : details.get("identity_provider");
        String redirect = details == null ? null : first(details, "redirect_uri", "redirect_uri_param");
        return classify(new Input(
                event.getType().name(),
                event.getError(),
                event.getClientId(),
                provider,
                redirect,
                false));
    }

    public static Result classify(Input input) {
        if (input == null || input.type() == null || input.type().isBlank()) {
            return ignore();
        }
        String type = input.type();
        String error = blankToNull(input.error());
        String client = token(input.clientId());
        String provider = providerName(input.provider(), type);

        if ("LOGIN".equals(type)) {
            return new Result(Bucket.SUCCESS, provider, client, "login");
        }
        if (isIdpSuccess(type) || "CODE_TO_TOKEN".equals(type) || "LOGOUT".equals(type)
                || "REGISTER".equals(type) || "CLIENT_LOGIN".equals(type)) {
            return ignore();
        }
        if ("LOGOUT_ERROR".equals(type)) {
            return new Result(Bucket.NOISE, provider, client, "logout_error");
        }
        if (error == null && !type.endsWith("_ERROR")) {
            return ignore();
        }

        if ("cookie_not_found".equals(error)) {
            return new Result(Bucket.NOISE, provider, client, "cookie_not_found");
        }
        if ("invalid_redirect_uri".equals(error)) {
            if (dobberRedirect(input.redirectUri())) {
                return new Result(Bucket.CONFIG, provider, client, "invalid_redirect_uri");
            }
            return new Result(Bucket.NOISE, provider, client, "invalid_redirect_uri");
        }
        if ("client_not_found".equals(error)) {
            if (knownClient(input.clientId())) {
                return new Result(Bucket.CONFIG, provider, client, "client_not_found");
            }
            return new Result(Bucket.NOISE, provider, client, "client_not_found");
        }
        if ("user_not_found".equals(error)) {
            return new Result(Bucket.NOISE, provider, client, "user_not_found");
        }
        if (USER_ERRORS.contains(error)) {
            return new Result(Bucket.USER, provider, client, error);
        }
        if (NOISE_ERRORS.contains(error)) {
            return new Result(Bucket.NOISE, provider, client, error);
        }
        if (input.upstreamCall() || SYSTEM_ERRORS.contains(error) || isSystemType(type) || type.endsWith("_ERROR")) {
            return new Result(Bucket.SYSTEM, provider, client, error == null ? type : error);
        }
        return ignore();
    }

    public static Result emailSend(String kind, boolean success, int status) {
        String provider = "login-code".equals(kind) ? "email-code" : "password";
        if (success) {
            return new Result(Bucket.IGNORE, provider, "-", "email_send_ok");
        }
        if (status == 400) {
            return new Result(Bucket.USER, provider, "-", "email_code_http_400");
        }
        return new Result(Bucket.SYSTEM, provider, "-", "email_code_send_failure");
    }

    public static Result emailCodeRejected() {
        return new Result(Bucket.USER, "email-code", "-", "email_code_rejected");
    }

    static boolean dobberRedirect(String redirectUri) {
        String host = hostOf(redirectUri);
        if (host == null) {
            return false;
        }
        if ("localhost".equals(host) || "127.0.0.1".equals(host) || host.endsWith(".localhost")) {
            return true;
        }
        if ("works.xen.ds".equals(host) || host.startsWith("works.xen.ds.") || host.endsWith(".works.xen.ds")) {
            return true;
        }
        for (String domain : DOBBER_DOMAINS) {
            if (host.equals(domain) || host.endsWith("." + domain)) {
                return true;
            }
        }
        return false;
    }

    static boolean knownClient(String clientId) {
        if (clientId == null || clientId.isBlank()) {
            return false;
        }
        return KNOWN_CLIENTS.contains(clientId.trim());
    }

    static String providerName(String identityProvider, String type) {
        if (identityProvider != null && !identityProvider.isBlank()) {
            String alias = identityProvider.trim().toLowerCase(Locale.ROOT);
            if ("twitter".equals(alias)) {
                return "x";
            }
            return alias;
        }
        if (type != null && type.startsWith("IDENTITY_PROVIDER")) {
            return "idp";
        }
        return "password";
    }

    static String hostOf(String redirectUri) {
        if (redirectUri == null || redirectUri.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(redirectUri.trim());
            String scheme = uri.getScheme();
            if (scheme != null && !"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
                return scheme.toLowerCase(Locale.ROOT);
            }
            String host = uri.getHost();
            if (host == null || host.isBlank()) {
                return null;
            }
            return host.toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static boolean isIdpSuccess(String type) {
        return "IDENTITY_PROVIDER_LOGIN".equals(type)
                || "IDENTITY_PROVIDER_FIRST_LOGIN".equals(type)
                || "IDENTITY_PROVIDER_POST_LOGIN".equals(type)
                || "IDENTITY_PROVIDER_RESPONSE".equals(type)
                || "IDENTITY_PROVIDER_RETRIEVE_TOKEN".equals(type);
    }

    private static boolean isSystemType(String type) {
        return type.startsWith("SEND_") && type.endsWith("_EMAIL_ERROR")
                || "IDENTITY_PROVIDER_ERROR".equals(type)
                || "IDENTITY_PROVIDER_LOGIN_ERROR".equals(type)
                || "IDENTITY_PROVIDER_FIRST_LOGIN_ERROR".equals(type)
                || "IDENTITY_PROVIDER_POST_LOGIN_ERROR".equals(type)
                || "IDENTITY_PROVIDER_RESPONSE_ERROR".equals(type)
                || "IDENTITY_PROVIDER_RETRIEVE_TOKEN_ERROR".equals(type);
    }

    private static Result ignore() {
        return new Result(Bucket.IGNORE, "password", "-", "ignore");
    }

    private static String first(Map<String, String> details, String... keys) {
        for (String key : keys) {
            String value = details.get(key);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value;
    }

    private static String token(String value) {
        if (value == null || value.isBlank()) {
            return "-";
        }
        return value.trim();
    }
}
