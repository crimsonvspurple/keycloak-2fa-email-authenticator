package com.mesutpiskin.keycloak.auth.email.ds.login;

import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.keycloak.events.Event;

import com.mesutpiskin.keycloak.auth.email.ds.idp.DsServerErrorEvents;

/**
 * Sorts a Keycloak event or an email-code send into the login-stats buckets.
 * Noise never enters the alert ratios. Success is {@code LOGIN} only, so a
 * social sign-in is not counted again from {@code IDENTITY_PROVIDER_LOGIN}.
 * Only a person who signs in counts: not a service's password grant, not the
 * admin realm, and not a visitor whose session cookie was enough.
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
            String realm,
            String grantType,
            boolean loginSession,
            DsLoginVisit visit) {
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

    /** Names that may appear in an alert or a rollup line. A caller can type any alias into the broker URL. */
    static final Set<String> KNOWN_PROVIDERS = Set.of(
            "password",
            "email-code",
            "google",
            "apple",
            "x",
            "facebook",
            "linkedin",
            "dobbersports");

    /** Stands for every client id and provider alias that is not ours. */
    static final String OTHER = "other";

    private static final String ADMIN_REALM = "master";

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

    private DsLoginClassifier() {
    }

    public static Result classify(Event event) {
        return classify(event, DsLoginVisit.PLAIN);
    }

    public static Result classify(Event event, DsLoginVisit visit) {
        if (event == null || event.getType() == null) {
            return ignore();
        }
        Map<String, String> details = event.getDetails();
        String provider = details == null ? null : details.get("identity_provider");
        if (blankToNull(provider) == null && details != null) {
            // Email-code success is still a LOGIN with no identity_provider.
            provider = details.get("ds_login_method");
        }
        String redirect = details == null ? null : first(details, "redirect_uri", "redirect_uri_param");
        return classify(new Input(
                event.getType().name(),
                event.getError(),
                event.getClientId(),
                provider,
                redirect,
                event.getRealmName(),
                details == null ? null : details.get("grant_type"),
                // Keycloak adds code_id once it has found the visitor's login session.
                details != null && blankToNull(details.get("code_id")) != null,
                visit == null ? DsLoginVisit.PLAIN : visit));
    }

    public static Result classify(Input input) {
        if (input == null || input.type() == null || input.type().isBlank()) {
            return ignore();
        }
        String type = input.type();
        String error = blankToNull(input.error());
        String client = clientName(input.clientId());
        String alias = blankToNull(input.provider()) == null ? input.visit().broker() : input.provider();
        String provider = providerName(alias, type);

        if (ADMIN_REALM.equals(input.realm())) {
            return ignore();
        }
        if ("LOGIN".equals(type)) {
            // The token endpoint names a grant: a service such as ds-api signed in, not a visitor.
            if (blankToNull(input.grantType()) != null || input.visit().repeat()) {
                return ignore();
            }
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
            // Back from the provider and the cookie is gone: this person cannot sign in.
            Bucket bucket = input.visit().returned() ? Bucket.SYSTEM : Bucket.NOISE;
            return new Result(bucket, provider, client, "cookie_not_found");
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
        String reason = error == null ? type : error;
        if (NOISE_ERRORS.contains(reason) || !isSignIn(type)) {
            return new Result(Bucket.NOISE, provider, client, reason);
        }
        if (type.startsWith("IDENTITY_PROVIDER") && !input.loginSession()) {
            // A bot that opened a broker URL. Nobody was signing in, and no provider was asked.
            return new Result(Bucket.NOISE, provider, client, reason);
        }
        if (USER_ERRORS.contains(reason) || DsServerErrorEvents.userError(reason)) {
            return new Result(Bucket.USER, provider, client, reason);
        }
        return new Result(Bucket.SYSTEM, provider, client, reason);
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
            return KNOWN_PROVIDERS.contains(alias) ? alias : OTHER;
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

    /** Events that are part of signing in. A failed password change or a refused admin token is not. */
    private static boolean isSignIn(String type) {
        return "LOGIN_ERROR".equals(type)
                || "CODE_TO_TOKEN_ERROR".equals(type)
                || "REGISTER_ERROR".equals(type)
                || "RESET_PASSWORD_ERROR".equals(type)
                || type.startsWith("SEND_") && type.endsWith("_ERROR")
                || type.startsWith("IDENTITY_PROVIDER") && type.endsWith("_ERROR");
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

    /** Keycloak puts the client_id of the URL on the event before it looks the client up. */
    private static String clientName(String value) {
        if (value == null || value.isBlank()) {
            return "-";
        }
        return knownClient(value) ? value.trim() : OTHER;
    }
}
