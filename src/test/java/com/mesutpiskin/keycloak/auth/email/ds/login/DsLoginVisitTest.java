package com.mesutpiskin.keycloak.auth.email.ds.login;

import org.junit.jupiter.api.Test;
import org.keycloak.events.Event;
import org.keycloak.events.EventType;
import org.keycloak.models.AuthenticatedClientSessionModel;
import org.keycloak.models.ClientModel;
import org.keycloak.models.KeycloakContext;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.UserSessionModel;
import org.keycloak.services.managers.AuthenticationManager;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DsLoginVisitTest {

    @Test
    void aSignInThroughTheSessionCookieIsARepeat() {
        assertTrue(DsLoginVisit.of(session("true"), login()).repeat());
        assertFalse(DsLoginVisit.of(session(null), login()).repeat());
    }

    @Test
    void aSessionWithoutARequestIsAPlainVisit() {
        KeycloakSession broken = mock(KeycloakSession.class);
        when(broken.getContext()).thenThrow(new IllegalStateException("no request"));
        Event lost = new Event();
        lost.setType(EventType.IDENTITY_PROVIDER_LOGIN_ERROR);
        lost.setError("cookie_not_found");
        assertEquals(DsLoginVisit.PLAIN, DsLoginVisit.of(broken, login()));
        assertEquals(DsLoginVisit.PLAIN, DsLoginVisit.of(broken, lost));
        assertEquals(DsLoginVisit.PLAIN, DsLoginVisit.of(null, login()));
        assertEquals(DsLoginVisit.PLAIN, DsLoginVisit.of(broken, null));
    }

    private static Event login() {
        Event event = new Event();
        event.setType(EventType.LOGIN);
        return event;
    }

    private static KeycloakSession session(String note) {
        KeycloakSession session = mock(KeycloakSession.class);
        KeycloakContext context = mock(KeycloakContext.class);
        ClientModel client = mock(ClientModel.class);
        UserSessionModel user = mock(UserSessionModel.class);
        AuthenticatedClientSessionModel clientSession = mock(AuthenticatedClientSessionModel.class);
        when(session.getContext()).thenReturn(context);
        when(context.getUserSession()).thenReturn(user);
        when(context.getClient()).thenReturn(client);
        when(client.getId()).thenReturn("client-uuid");
        when(user.getAuthenticatedClientSessionByClient("client-uuid")).thenReturn(clientSession);
        when(clientSession.getNote(AuthenticationManager.SSO_AUTH)).thenReturn(note);
        return session;
    }
}
