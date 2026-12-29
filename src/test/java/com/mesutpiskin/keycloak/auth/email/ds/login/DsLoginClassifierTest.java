package com.mesutpiskin.keycloak.auth.email.ds.login;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.keycloak.events.Event;
import org.keycloak.events.EventType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class DsLoginClassifierTest {

    @Test
    void loginSuccessUsesIdentityProviderOrPassword() {
        assertEquals(DsLoginClassifier.Bucket.SUCCESS, classify("LOGIN", null, "gp-web", "google", null).bucket());
        assertEquals("google", classify("LOGIN", null, "gp-web", "google", null).provider());
        assertEquals("password", classify("LOGIN", null, "gp-web", null, null).provider());
        Event emailCode = login("ds", Map.of("ds_login_method", "email-code"));
        assertEquals("email-code", DsLoginClassifier.classify(emailCode).provider());
        Event passwordWins = login("ds", Map.of("identity_provider", "google", "ds_login_method", "email-code"));
        assertEquals("google", DsLoginClassifier.classify(passwordWins).provider());
        assertEquals("x", classify("LOGIN", null, "geek-web", "twitter", null).provider());
        assertEquals(DsLoginClassifier.Bucket.IGNORE,
                classify("IDENTITY_PROVIDER_LOGIN", null, "gp-web", "google", null).bucket());
        assertEquals(DsLoginClassifier.Bucket.IGNORE,
                classify("IDENTITY_PROVIDER_FIRST_LOGIN", null, "gp-web", "apple", null).bucket());
        assertEquals(DsLoginClassifier.Bucket.IGNORE,
                classify("CODE_TO_TOKEN", null, "gp-web", null, null).bucket());
    }

    @Test
    void crawlerCookieNotFoundAndProbeRedirectsAreNoise() {
        assertEquals(DsLoginClassifier.Bucket.NOISE,
                classify("IDENTITY_PROVIDER_LOGIN_ERROR", "cookie_not_found", "gp-web", "google", null).bucket());
        assertEquals(DsLoginClassifier.Bucket.NOISE,
                classify("LOGIN_ERROR", "invalid_redirect_uri", "gp-web", null, "https://golem.com/callback").bucket());
        assertEquals(DsLoginClassifier.Bucket.NOISE,
                classify("LOGIN_ERROR", "client_not_found", "scanner-bot", null, null).bucket());
        assertEquals(DsLoginClassifier.Bucket.NOISE,
                classify("LOGIN_ERROR", "invalid_request", "gp-web", null, null).bucket());
        assertEquals(DsLoginClassifier.Bucket.NOISE,
                classify("LOGOUT_ERROR", "invalid_redirect_uri", "gp-web", null, "https://golem.com").bucket());
        assertEquals(DsLoginClassifier.Bucket.NOISE,
                classify("RESET_PASSWORD_ERROR", "user_not_found", "gp-web", null, null).bucket());
        assertEquals(DsLoginClassifier.Bucket.NOISE,
                classify("LOGIN_ERROR", "expired_code", "gp-web", null, null).bucket());
        assertEquals(DsLoginClassifier.Bucket.NOISE,
                classify("LOGIN_ERROR", "session_expired", "gp-web", null, null).bucket());
        assertEquals(DsLoginClassifier.Bucket.NOISE,
                classify("LOGIN_ERROR", "already_logged_in", "gp-web", null, null).bucket());
    }

    @Test
    void dobberRedirectAndKnownClientAreConfigFailures() {
        assertEquals(DsLoginClassifier.Bucket.CONFIG, classify("LOGIN_ERROR", "invalid_redirect_uri", "gp-web", null,
                "https://new.goaliepost.com/auth/callback").bucket());
        assertEquals(DsLoginClassifier.Bucket.CONFIG, classify("LOGIN_ERROR", "invalid_redirect_uri", "geek-web", null,
                "https://fantasyhockeygeek.com/auth/callback").bucket());
        assertEquals(DsLoginClassifier.Bucket.CONFIG, classify("LOGIN_ERROR", "invalid_redirect_uri", "dn-web", null,
                "https://app.dobbernomics.com/auth/callback").bucket());
        assertEquals(DsLoginClassifier.Bucket.CONFIG, classify("LOGIN_ERROR", "invalid_redirect_uri", "ds-web", null,
                "https://app.dobbersports.com/auth/callback").bucket());
        assertEquals(DsLoginClassifier.Bucket.CONFIG, classify("LOGIN_ERROR", "invalid_redirect_uri", "gp-web", null,
                "works.xen.ds.gp://auth/callback").bucket());
        assertEquals(DsLoginClassifier.Bucket.CONFIG, classify("LOGIN_ERROR", "invalid_redirect_uri", "gp-web", null,
                "http://localhost:3003/auth/callback").bucket());
        assertEquals(DsLoginClassifier.Bucket.CONFIG,
                classify("LOGIN_ERROR", "client_not_found", "gp-web", null, null).bucket());
        assertEquals(DsLoginClassifier.Bucket.CONFIG,
                classify("LOGIN_ERROR", "client_not_found", "ds-web", null, null).bucket());
    }

    @Test
    void systemAndUserBucketsCoverTheAlertRules() {
        assertEquals(DsLoginClassifier.Bucket.SYSTEM, classify("IDENTITY_PROVIDER_LOGIN_ERROR",
                "identity_provider_login_failure", "gp-web", "x", null).bucket());
        assertEquals(DsLoginClassifier.Bucket.SYSTEM, classify("IDENTITY_PROVIDER_LOGIN_ERROR",
                "identity_provider_error", "gp-web", "google", null).bucket());
        assertEquals(DsLoginClassifier.Bucket.SYSTEM,
                classify("CODE_TO_TOKEN_ERROR", "invalid_client", "gp-web", null, null).bucket());
        assertEquals(DsLoginClassifier.Bucket.SYSTEM,
                classify("SEND_RESET_PASSWORD_ERROR", "email_send_failed", "gp-web", null, null).bucket());
        assertEquals(DsLoginClassifier.Bucket.USER,
                classify("LOGIN_ERROR", "invalid_user_credentials", "gp-web", null, null).bucket());
        assertEquals(DsLoginClassifier.Bucket.USER,
                classify("LOGIN_ERROR", "user_temporarily_disabled", "gp-web", null, null).bucket());
        assertEquals(DsLoginClassifier.Bucket.USER,
                classify("LOGIN_ERROR", "user_disabled", "gp-web", null, null).bucket());
        assertEquals(DsLoginClassifier.Bucket.USER,
                classify("LOGIN_ERROR", "not_allowed", "gp-web", null, null).bucket());
        assertEquals(DsLoginClassifier.Bucket.USER, classify("IDENTITY_PROVIDER_LOGIN_ERROR",
                "invalid_code", "gp-web", "google", null).bucket());
        assertEquals(DsLoginClassifier.Bucket.SYSTEM, DsLoginClassifier.emailSend("login-code", false, 503).bucket());
        assertEquals(DsLoginClassifier.Bucket.SYSTEM, DsLoginClassifier.emailSend("login-code", false, 0).bucket());
        assertEquals(DsLoginClassifier.Bucket.SYSTEM, DsLoginClassifier.emailSend("login-code", false, -1).bucket());
        assertEquals(DsLoginClassifier.Bucket.USER, DsLoginClassifier.emailSend("login-code", false, 400).bucket());
        assertEquals(DsLoginClassifier.Bucket.USER, DsLoginClassifier.emailCodeRejected().bucket());
        assertFalse(DsLoginClassifier.emailSend("login-code", true, 200).counted());
    }

    @Test
    void aProviderNameFromTheUrlNeverLeavesTheClassifier() {
        for (String alias : List.of("<!channel>", "<https://evil.example|Sign in>", "a-scanner")) {
            DsLoginClassifier.Result result =
                    classify("IDENTITY_PROVIDER_LOGIN_ERROR", "identity_provider_error", "gp-web", alias, null);
            assertEquals("other", result.provider());
        }
        assertEquals("dobbersports",
                classify("LOGIN", null, "gp-web", "DobberSports", null).provider());
    }

    @Test
    void aClientIdFromTheUrlNeverLeavesTheClassifier() {
        assertEquals("other", classify("LOGIN_ERROR", "client_not_found", "someone@example.com", null, null).client());
        assertEquals("other", classify("LOGIN", null, "admin-cli", null, null).client());
        assertEquals("geek-web", classify("LOGIN", null, "geek-web", null, null).client());
        assertEquals("-", classify("LOGIN_ERROR", "invalid_request", null, null, null).client());
    }

    @Test
    void ordinaryMistakesAreNeverSystemFailures() {
        for (String type : List.of("UPDATE_PASSWORD_ERROR", "UPDATE_CREDENTIAL_ERROR", "UPDATE_PROFILE_ERROR")) {
            for (String error : List.of("password_confirm_error", "password_rejected", "email_in_use")) {
                assertEquals(DsLoginClassifier.Bucket.NOISE, classify(type, error, "gp-web", null, null).bucket(),
                        type + " " + error);
            }
        }
        for (String error : List.of("different_user_authenticated", "generic_authentication_error", "username_missing")) {
            assertEquals(DsLoginClassifier.Bucket.USER, classify("LOGIN_ERROR", error, "gp-web", null, null).bucket(),
                    error);
        }
        assertEquals(DsLoginClassifier.Bucket.USER,
                classify("REGISTER_ERROR", "invalid_registration", "gp-web", null, null).bucket());
        assertEquals(DsLoginClassifier.Bucket.SYSTEM,
                classify("LOGIN_ERROR", "a_server_problem", "gp-web", null, null).bucket());
        assertEquals(DsLoginClassifier.Bucket.NOISE,
                classify("REFRESH_TOKEN_ERROR", "a_server_problem", "gp-web", null, null).bucket());
    }

    @Test
    void aBrokerUrlOpenedWithoutALoginSessionIsNoise() {
        for (String error : List.of("identity_provider_error", "identity_provider_login_failure", "invalid_code")) {
            Event bot = brokerError(error, Map.of("identity_provider", "google"));
            assertEquals(DsLoginClassifier.Bucket.NOISE, DsLoginClassifier.classify(bot).bucket(), error);
        }
        Event person = brokerError("identity_provider_login_failure",
                Map.of("identity_provider", "google", "code_id", "a-login-session"));
        assertEquals(DsLoginClassifier.Bucket.SYSTEM, DsLoginClassifier.classify(person).bucket());
    }

    @Test
    void aCookieLostOnTheWayBackIsASystemFailure() {
        // Keycloak names no provider on the events of the callback.
        Event event = brokerError("cookie_not_found", Map.of());
        DsLoginClassifier.Result back = DsLoginClassifier.classify(event, new DsLoginVisit(false, "apple", true));
        assertEquals(DsLoginClassifier.Bucket.SYSTEM, back.bucket());
        assertEquals("apple", back.provider());
        assertEquals(DsLoginClassifier.Bucket.NOISE,
                DsLoginClassifier.classify(event, new DsLoginVisit(false, "apple", false)).bucket());
        assertEquals("other",
                DsLoginClassifier.classify(event, new DsLoginVisit(false, "<!channel>", true)).provider());
    }

    @Test
    void onlyAPersonWhoSignsInIsASuccess() {
        Event login = login("ds", Map.of());
        assertEquals(DsLoginClassifier.Bucket.SUCCESS, DsLoginClassifier.classify(login).bucket());
        assertEquals(DsLoginClassifier.Bucket.IGNORE,
                DsLoginClassifier.classify(login, new DsLoginVisit(true, null, false)).bucket());
        assertEquals(DsLoginClassifier.Bucket.IGNORE,
                DsLoginClassifier.classify(login("ds", Map.of("grant_type", "password"))).bucket());
        assertEquals(DsLoginClassifier.Bucket.IGNORE,
                DsLoginClassifier.classify(login("master", Map.of())).bucket());

        // Guessed passwords still count when they come through the token endpoint.
        Event guess = login("ds", Map.of("grant_type", "password"));
        guess.setType(EventType.LOGIN_ERROR);
        guess.setError("invalid_user_credentials");
        assertEquals(DsLoginClassifier.Bucket.USER, DsLoginClassifier.classify(guess).bucket());
    }

    @Test
    void eventDetailsSupplyProviderAndRedirect() {
        Event event = new Event();
        event.setType(EventType.LOGIN_ERROR);
        event.setError("invalid_redirect_uri");
        event.setClientId("gp-web");
        event.setDetails(Map.of("redirect_uri", "https://golem.com/cb"));
        DsLoginClassifier.Result result = DsLoginClassifier.classify(event);
        assertEquals(DsLoginClassifier.Bucket.NOISE, result.bucket());
        assertEquals("gp-web", result.client());
    }

    private static Event brokerError(String error, Map<String, String> details) {
        Event event = new Event();
        event.setType(EventType.IDENTITY_PROVIDER_LOGIN_ERROR);
        event.setError(error);
        event.setDetails(details);
        return event;
    }

    private static Event login(String realm, Map<String, String> details) {
        Event event = new Event();
        event.setType(EventType.LOGIN);
        event.setRealmName(realm);
        event.setClientId("gp-web");
        event.setDetails(details);
        return event;
    }

    private static DsLoginClassifier.Result classify(
            String type, String error, String client, String provider, String redirect) {
        return DsLoginClassifier.classify(new DsLoginClassifier.Input(
                type, error, client, provider, redirect, "ds", null, true, DsLoginVisit.PLAIN));
    }
}
