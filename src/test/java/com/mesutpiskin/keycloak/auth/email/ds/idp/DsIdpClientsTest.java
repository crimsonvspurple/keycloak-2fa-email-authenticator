package com.mesutpiskin.keycloak.auth.email.ds.idp;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import jakarta.ws.rs.core.MultivaluedHashMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.keycloak.events.Event;
import org.keycloak.events.EventType;
import org.keycloak.http.HttpRequest;
import org.keycloak.models.ClientModel;
import org.keycloak.models.KeycloakContext;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.KeycloakUriInfo;
import org.keycloak.models.RealmModel;
import org.keycloak.sessions.AuthenticationSessionModel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DsIdpClientsTest {

    @AfterEach
    void clear() {
        DsIdpCall.clearRequest();
    }

    @Test
    void loginSessionClientWins() {
        KeycloakSession session = sessionWithClient("geek-web");
        Event event = new Event();
        event.setClientId(null);
        assertEquals("geek-web", DsIdpClients.resolve(session, event));
    }

    @Test
    void callbackStateClientDataNamesTheSiteWithoutKeepingTheState() {
        String clientData = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"ru\":\"https://new.goaliepost.com/cb\",\"st\":\"app-state\"}"
                        .getBytes(StandardCharsets.UTF_8));
        String state = "session.tab.internal-client." + clientData;
        KeycloakSession session = callbackSession(state, Map.of());
        assertEquals("gp-web", DsIdpClients.resolve(session, new Event()));
        assertEquals("https://new.goaliepost.com/cb", DsIdpClients.redirectFromClientData(clientData));
        assertFalse(DsIdpClients.resolve(session, new Event()).contains("session"));
    }

    @Test
    void geekHostIsNotTreatedAsTheDobberSportsApp() {
        assertEquals("geek-web", DsIdpClients.clientFromRedirect("https://new-geek.dobbersports.com/"));
        assertEquals("geek-web", DsIdpClients.clientFromRedirect("https://www.fantasyhockeygeek.com/app"));
        assertEquals("dn-web", DsIdpClients.clientFromRedirect("https://new.dobbernomics.com/"));
        assertEquals("ds-web", DsIdpClients.clientFromRedirect("https://www.dobbersports.com/"));
        assertEquals("gp-web", DsIdpClients.clientFromRedirect("https://www.goaliepost.com/"));
    }

    @Test
    void aRequestWithNoClientIsNone() {
        KeycloakSession session = callbackSession(null, Map.of());
        assertEquals(DsIdpClients.NONE, DsIdpClients.resolve(session, new Event()));
        assertEquals(DsIdpClients.NONE, DsIdpClients.resolve(null, null));
    }

    @Test
    void queryClientIdIsUsedOnTheBrokerLoginUrl() {
        KeycloakSession session = callbackSession(null, Map.of("client_id", "dn-web"));
        assertEquals("dn-web", DsIdpClients.resolve(session, new Event()));
    }

    @Test
    void eventSessionStillSeesTheUpstreamCallFromTheRequestThread() {
        KeycloakSession request = mock(KeycloakSession.class);
        DsIdpCall call = new DsIdpCall("https://oauth2.googleapis.com/token", 401, StandardCharsets.UTF_8);
        when(request.getAttribute("ds.idp.upstream")).thenReturn(null);
        DsIdpCall.remember(request, call);

        KeycloakSession eventSession = mock(KeycloakSession.class);
        when(eventSession.getAttribute("ds.idp.upstream")).thenReturn(null);
        assertEquals(1, DsIdpCall.recorded(eventSession).size());
        assertEquals(401, DsIdpCall.recorded(eventSession).get(0).status());
        assertFalse(DsBrokerFailures.cookieNoise(eventSession, null));
    }

    @Test
    void callbackFailureEventNamesTheProviderFromTheUrl() {
        KeycloakSession session = callbackSession("code.tab.client", Map.of());
        Event event = new Event();
        event.setType(EventType.IDENTITY_PROVIDER_LOGIN_ERROR);
        event.setError("identity_provider_login_failure");
        assertEquals("google", DsIdpClients.provider(session, event));
    }

    private static KeycloakSession sessionWithClient(String clientId) {
        KeycloakSession session = mock(KeycloakSession.class);
        KeycloakContext context = mock(KeycloakContext.class);
        AuthenticationSessionModel auth = mock(AuthenticationSessionModel.class);
        ClientModel client = mock(ClientModel.class);
        when(session.getContext()).thenReturn(context);
        when(context.getAuthenticationSession()).thenReturn(auth);
        when(auth.getClient()).thenReturn(client);
        when(client.getClientId()).thenReturn(clientId);
        return session;
    }

    private static KeycloakSession callbackSession(String state, Map<String, String> query) {
        KeycloakSession session = mock(KeycloakSession.class);
        KeycloakContext context = mock(KeycloakContext.class);
        KeycloakUriInfo uri = mock(KeycloakUriInfo.class);
        HttpRequest request = mock(HttpRequest.class);
        RealmModel realm = mock(RealmModel.class);
        MultivaluedHashMap<String, String> params = new MultivaluedHashMap<>(query);
        if (state != null) {
            params.putSingle("state", state);
            params.putSingle("code", "should-not-be-logged");
        }
        when(session.getContext()).thenReturn(context);
        when(context.getAuthenticationSession()).thenReturn(null);
        when(context.getClient()).thenReturn(null);
        when(context.getUri()).thenReturn(uri);
        when(context.getHttpRequest()).thenReturn(request);
        when(context.getRealm()).thenReturn(realm);
        when(uri.getPath()).thenReturn("/realms/ds/broker/google/endpoint");
        when(uri.getQueryParameters()).thenReturn(params);
        when(request.getHttpMethod()).thenReturn("GET");
        when(session.getAttribute("ds.idp.upstream")).thenReturn(List.of());
        return session;
    }
}
