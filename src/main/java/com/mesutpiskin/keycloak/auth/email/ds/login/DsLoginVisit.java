package com.mesutpiskin.keycloak.auth.email.ds.login;

import org.keycloak.events.Event;
import org.keycloak.events.EventType;
import org.keycloak.models.AuthenticatedClientSessionModel;
import org.keycloak.models.ClientModel;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.UserSessionModel;
import org.keycloak.services.managers.AuthenticationManager;

import com.mesutpiskin.keycloak.auth.email.ds.idp.DsBrokerFailures;

/**
 * What the event itself does not say about the request behind it.
 *
 * @param repeat the visitor was signed in already, and the session cookie alone
 *        opened the app. Keycloak fires {@code LOGIN} for that as well
 * @param broker the provider alias in the URL, when a request to a broker URL
 *        failed. Keycloak leaves it out of the events of the callback
 * @param returned the provider sent the visitor back with a code and a state
 */
public record DsLoginVisit(boolean repeat, String broker, boolean returned) {

    public static final DsLoginVisit PLAIN = new DsLoginVisit(false, null, false);

    /**
     * Keycloak hands an error event to the listener in a session of its own.
     * That one has the request, but neither the login session nor the upstream
     * calls. A success event arrives in the session of the request.
     */
    public static DsLoginVisit of(KeycloakSession session, Event event) {
        if (session == null || event == null || event.getType() == null) {
            return PLAIN;
        }
        if (event.getType() == EventType.LOGIN) {
            return new DsLoginVisit(sessionCookie(session), null, false);
        }
        if (event.getError() == null) {
            return PLAIN;
        }
        String broker = DsBrokerFailures.requestedAlias(session);
        return broker == null ? PLAIN
                : new DsLoginVisit(false, broker, DsBrokerFailures.returnedFromProvider(session));
    }

    private static boolean sessionCookie(KeycloakSession session) {
        try {
            UserSessionModel user = session.getContext().getUserSession();
            ClientModel client = session.getContext().getClient();
            if (user == null || client == null) {
                return false;
            }
            AuthenticatedClientSessionModel clientSession = user.getAuthenticatedClientSessionByClient(client.getId());
            return clientSession != null && AuthenticationManager.isSSOAuthentication(clientSession);
        } catch (RuntimeException ex) {
            // Counted as a new sign-in, as before.
            return false;
        }
    }
}
