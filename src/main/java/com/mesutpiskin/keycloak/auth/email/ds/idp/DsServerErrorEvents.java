package com.mesutpiskin.keycloak.auth.email.ds.idp;

import java.util.Set;

import org.jboss.logging.Logger;
import org.keycloak.events.Event;
import org.keycloak.models.IdentityProviderModel;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;

/**
 * Decides which Keycloak {@code *_ERROR} events belong in the reviewer file.
 * Wrong passwords, expired codes, and other ordinary user mistakes stay out.
 */
public final class DsServerErrorEvents {

    public static final String CATEGORY = "com.mesutpiskin.keycloak.auth.email.ds.errors";
    public static final Logger LOG = Logger.getLogger(CATEGORY);

    static final Set<String> USER_ERRORS = Set.of(
            "invalid_user_credentials",
            "user_not_found",
            "user_disabled",
            "user_temporarily_disabled",
            "invalid_code",
            "expired_code",
            "invalid_token",
            "invalid_token_type",
            "cookie_not_found",
            "session_expired",
            "user_session_not_found",
            "invalid_authentication_session",
            "different_user_authenticated",
            "different_user_authenticating",
            "already_logged_in",
            "not_logged_in",
            "consent_denied",
            "rejected_by_user",
            "access_denied",
            "username_missing",
            "username_in_use",
            "email_in_use",
            "email_already_verified",
            "password_confirm_error",
            "password_missing",
            "password_rejected",
            "invalid_email",
            "invalid_form",
            "invalid_input",
            "invalid_registration",
            "expired_oauth2_device_code",
            "invalid_oauth2_device_code",
            "invalid_oauth2_user_code",
            "slow_down",
            "not_allowed",
            "resolve_required_actions",
            "generic_authentication_error",
            "credential_not_found",
            "missing_credential_id",
            "missing_tx_code",
            "invalid_tx_code",
            "code_verifier_missing",
            "invalid_code_verifier",
            "pkce_verification_failed",
            "invalid_code_challenge_method",
            "identity_provider_link_confirmed_already",
            "federated_identity_account_exists",
            "user_org_member_already");

    private DsServerErrorEvents() {
    }

    /** An ordinary user mistake, such as two new passwords that do not match. Not a server problem. */
    public static boolean userError(String error) {
        return error != null && USER_ERRORS.contains(error);
    }

    public static boolean include(String type, String error) {
        if (type == null || !type.endsWith("_ERROR")) {
            return false;
        }
        return error == null || error.isBlank() || !USER_ERRORS.contains(error);
    }

    public static String line(String type, String realm, String clientId, String error, String provider, String userId) {
        return "Keycloak server error"
                + " type=" + DsIdpSnippets.safeToken(type, 80)
                + " realm=" + DsIdpSnippets.safeToken(realm, 80)
                + " client_id=" + DsIdpFailureLog.clientToken(clientId)
                + " error=" + DsIdpSnippets.safeToken(error, 80)
                + " provider=" + DsIdpSnippets.safeToken(provider, 80)
                + " user_id=" + safeUser(userId);
    }

    public static void log(Event event) {
        log(null, event);
    }

    public static void log(KeycloakSession session, Event event) {
        if (event == null || event.getType() == null || !include(event.getType().name(), event.getError())) {
            return;
        }
        String type = event.getType().name();
        String provider = DsIdpClients.provider(session, event);
        String clientId = DsIdpClients.resolve(session, event);
        LOG.error(line(type, event.getRealmName(), clientId, event.getError(), provider, event.getUserId()));
        if (type.startsWith("IDENTITY_PROVIDER") && type.endsWith("_ERROR")) {
            logIdpFailure(session, event, provider, clientId);
        }
    }

    /**
     * The WARN with stage and upstream detail used to be written only while
     * restyling the broker response. Error events still arrive when that hook
     * does not run, so the same line is written here unless the response hook
     * already did.
     */
    private static void logIdpFailure(KeycloakSession session, Event event, String provider, String clientId) {
        if (session == null || DsBrokerFailures.cookieNoise(session, null)) {
            return;
        }
        RealmModel realm = session.getContext() == null ? null : session.getContext().getRealm();
        IdentityProviderModel idp = realm == null || provider == null ? null : realm.getIdentityProviderByAlias(provider);
        DsBrokerFailures.Chosen chosen = DsBrokerFailures.choose(session, idp);
        String alias = provider == null ? DsBrokerFailures.requestedAlias(session) : provider;
        String realmName = event.getRealmName();
        if (realmName == null && realm != null) {
            realmName = realm.getName();
        }
        DsIdpFailureLog.log(alias, realmName, clientId, chosen.stage(), chosen.status(), chosen.snippet());
    }

    public static void logAdmin(String operation, String realm, String clientId, String error, String resourcePath) {
        if (error == null || error.isBlank() || USER_ERRORS.contains(error)) {
            return;
        }
        String path = resourcePath == null ? "-" : resourcePath;
        int query = path.indexOf('?');
        if (query >= 0) {
            path = path.substring(0, query);
        }
        LOG.error("Keycloak admin error"
                + " operation=" + DsIdpSnippets.safeToken(operation, 40)
                + " realm=" + DsIdpSnippets.safeToken(realm, 80)
                + " client_id=" + DsIdpFailureLog.clientToken(clientId)
                + " error=" + DsIdpSnippets.safeToken(error, 80)
                + " resource=" + DsIdpSnippets.safeToken(path.replace('/', '.'), 120));
    }

    private static String safeUser(String userId) {
        if (userId == null || userId.isBlank() || userId.indexOf('@') >= 0) {
            return "-";
        }
        return DsIdpSnippets.safeToken(userId, 80);
    }
}
