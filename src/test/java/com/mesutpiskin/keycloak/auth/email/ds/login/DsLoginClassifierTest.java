package com.mesutpiskin.keycloak.auth.email.ds.login;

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

    private static DsLoginClassifier.Result classify(
            String type, String error, String client, String provider, String redirect) {
        return DsLoginClassifier.classify(new DsLoginClassifier.Input(type, error, client, provider, redirect, false));
    }
}
