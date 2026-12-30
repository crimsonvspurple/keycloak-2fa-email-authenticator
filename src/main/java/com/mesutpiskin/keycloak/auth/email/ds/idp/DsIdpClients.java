package com.mesutpiskin.keycloak.auth.email.ds.idp;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;

import jakarta.ws.rs.core.MultivaluedMap;

import org.keycloak.events.Event;
import org.keycloak.http.HttpRequest;
import org.keycloak.models.ClientModel;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.sessions.AuthenticationSessionModel;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Names the Dobber client behind a broker request. The callback URL has no
 * {@code client_id}, and Keycloak's error event often leaves it blank, so the
 * login session, {@code client_data}, and the redirect host are tried next.
 * Tokens, codes, cookies, and the raw {@code state} are never returned.
 */
public final class DsIdpClients {

    public static final String NONE = "none";

    private static final ObjectMapper JSON = new ObjectMapper();

    private DsIdpClients() {
    }

    public static String resolve(KeycloakSession session, Event event) {
        String fromEvent = event == null ? null : blankToNull(event.getClientId());
        if (fromEvent != null) {
            return fromEvent;
        }
        String fromSession = fromSession(session);
        if (fromSession != null) {
            return fromSession;
        }
        String fromRequest = fromRequest(session);
        if (fromRequest != null) {
            return fromRequest;
        }
        String fromRedirect = clientFromRedirect(redirectOf(event));
        return fromRedirect == null ? NONE : fromRedirect;
    }

    public static String provider(KeycloakSession session, Event event) {
        if (event != null && event.getDetails() != null) {
            String alias = blankToNull(event.getDetails().get("identity_provider"));
            if (alias != null) {
                return alias;
            }
        }
        return DsBrokerFailures.requestedAlias(session);
    }

    static String clientFromRedirect(String redirectUri) {
        String host = hostOf(redirectUri);
        if (host == null) {
            return null;
        }
        if (host.equals("new-geek.dobbersports.com") || host.endsWith(".new-geek.dobbersports.com")
                || host.equals("fantasyhockeygeek.com") || host.endsWith(".fantasyhockeygeek.com")) {
            return "geek-web";
        }
        if (host.equals("goaliepost.com") || host.endsWith(".goaliepost.com")) {
            return "gp-web";
        }
        if (host.equals("dobbernomics.com") || host.endsWith(".dobbernomics.com")) {
            return "dn-web";
        }
        if (host.equals("dobbersports.com") || host.endsWith(".dobbersports.com")) {
            return "ds-web";
        }
        return null;
    }

    static String redirectFromClientData(String clientData) {
        if (clientData == null || clientData.isBlank()) {
            return null;
        }
        try {
            byte[] decoded = Base64.getUrlDecoder().decode(pad(clientData.trim()));
            JsonNode root = JSON.readTree(new String(decoded, StandardCharsets.UTF_8));
            JsonNode redirect = root.get("ru");
            if (redirect == null || redirect.isNull()) {
                return null;
            }
            String value = redirect.asText();
            return value == null || value.isBlank() ? null : value;
        } catch (RuntimeException | java.io.IOException ex) {
            return null;
        }
    }

    static String clientDataFromState(String state) {
        if (state == null || state.isBlank()) {
            return null;
        }
        String[] parts = state.split("\\.", 4);
        return parts.length == 4 ? parts[3] : null;
    }

    private static String fromSession(KeycloakSession session) {
        if (session == null || session.getContext() == null) {
            return null;
        }
        try {
            AuthenticationSessionModel auth = session.getContext().getAuthenticationSession();
            if (auth != null && auth.getClient() != null) {
                String id = blankToNull(auth.getClient().getClientId());
                if (id != null) {
                    return id;
                }
                String fromRedirect = clientFromRedirect(auth.getRedirectUri());
                if (fromRedirect != null) {
                    return fromRedirect;
                }
            }
            ClientModel client = session.getContext().getClient();
            if (client != null) {
                return blankToNull(client.getClientId());
            }
        } catch (RuntimeException ex) {
            return null;
        }
        return null;
    }

    private static String fromRequest(KeycloakSession session) {
        if (session == null || session.getContext() == null) {
            return null;
        }
        try {
            String clientId = firstQuery(session, "client_id");
            if (clientId != null) {
                return clientId;
            }
            String redirect = firstQuery(session, "redirect_uri");
            String fromRedirect = clientFromRedirect(redirect);
            if (fromRedirect != null) {
                return fromRedirect;
            }
            String clientData = firstQuery(session, "client_data");
            fromRedirect = clientFromRedirect(redirectFromClientData(clientData));
            if (fromRedirect != null) {
                return fromRedirect;
            }
            String state = firstParam(session, "state");
            fromRedirect = clientFromRedirect(redirectFromClientData(clientDataFromState(state)));
            if (fromRedirect != null) {
                return fromRedirect;
            }
            return clientFromInternalId(session, internalClientId(state));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static String clientFromInternalId(KeycloakSession session, String internalId) {
        if (internalId == null || session == null || session.getContext() == null) {
            return null;
        }
        RealmModel realm = session.getContext().getRealm();
        if (realm == null) {
            return null;
        }
        ClientModel client = realm.getClientById(internalId);
        return client == null ? null : blankToNull(client.getClientId());
    }

    /** Keycloak state is {@code code.tab.clientUuid.clientData}. Only the uuid is used, and it is not logged. */
    private static String internalClientId(String state) {
        if (state == null || state.isBlank()) {
            return null;
        }
        String[] parts = state.split("\\.", 4);
        return parts.length >= 3 ? blankToNull(parts[2]) : null;
    }

    private static String firstQuery(KeycloakSession session, String name) {
        try {
            if (session.getContext().getUri() != null) {
                String value = first(session.getContext().getUri().getQueryParameters(), name);
                if (value != null) {
                    return value;
                }
            }
        } catch (RuntimeException ex) {
            // Fall through to the form body.
        }
        return form(session, name);
    }

    private static String firstParam(KeycloakSession session, String name) {
        String query = firstQuery(session, name);
        return query != null ? query : form(session, name);
    }

    private static String form(KeycloakSession session, String name) {
        try {
            HttpRequest request = session.getContext().getHttpRequest();
            if (request == null || !"POST".equalsIgnoreCase(request.getHttpMethod())) {
                return null;
            }
            return first(request.getDecodedFormParameters(), name);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static String first(MultivaluedMap<String, String> parameters, String name) {
        if (parameters == null) {
            return null;
        }
        return blankToNull(parameters.getFirst(name));
    }

    private static String redirectOf(Event event) {
        if (event == null || event.getDetails() == null) {
            return null;
        }
        Map<String, String> details = event.getDetails();
        String redirect = blankToNull(details.get("redirect_uri"));
        return redirect != null ? redirect : blankToNull(details.get("redirect_uri_param"));
    }

    private static String hostOf(String redirectUri) {
        if (redirectUri == null || redirectUri.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(redirectUri.trim());
            String host = uri.getHost();
            return host == null || host.isBlank() ? null : host.toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static String pad(String value) {
        int remainder = value.length() % 4;
        if (remainder == 0) {
            return value;
        }
        return value + "====".substring(remainder);
    }

    private static String blankToNull(String value) {
        if (value == null || value.isBlank() || "-".equals(value) || NONE.equals(value)) {
            return null;
        }
        return value.trim();
    }
}
