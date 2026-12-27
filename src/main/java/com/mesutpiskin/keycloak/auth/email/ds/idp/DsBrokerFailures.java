package com.mesutpiskin.keycloak.auth.email.ds.idp;

import java.net.URI;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Response;

import org.keycloak.http.HttpRequest;
import org.keycloak.models.IdentityProviderModel;
import org.keycloak.forms.login.LoginFormsProvider;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.RealmModel;
import org.keycloak.services.Urls;
import org.keycloak.sessions.AuthenticationSessionModel;

/**
 * Social broker failures leave Keycloak's login error page with HTTP 502.
 * Cloudflare replaces an origin 502 or 504 with its own Bad gateway page,
 * so the browser never sees the theme. This rewrites that response to 400
 * and renders the ds error page instead.
 */
public final class DsBrokerFailures {

    private static final Pattern BROKER_PATH = Pattern.compile(
            "(?:^|/)realms/([^/]+)/broker/([^/]+)/(endpoint|login)(?:/.*)?$");

    /** Session code, tab id and client, which Keycloak joins with dots. The client data after them is optional. */
    private static final Pattern KEYCLOAK_STATE = Pattern.compile("[^.]+\\.[^.]+\\.[^.]+(?:\\..*)?");

    private DsBrokerFailures() {
    }

    public record Target(String realm, String alias, boolean callback) {
    }

    public static Target parse(String path) {
        if (path == null) {
            return null;
        }
        Matcher matcher = BROKER_PATH.matcher(path);
        if (!matcher.find()) {
            return null;
        }
        return new Target(matcher.group(1), matcher.group(2), "endpoint".equals(matcher.group(3)));
    }

    public static boolean isFailureStatus(int status) {
        return status == 400 || status == 401 || status == 403 || status == 404
                || status == 500 || status == 502 || status == 503 || status == 504;
    }

    /** Status that proxies will pass through with the page body. */
    public static int viewerStatus(int status) {
        if (status == 500 || status == 502 || status == 503 || status == 504) {
            return 400;
        }
        return status;
    }

    public static boolean replaceWithPage(MediaType type, Object entity, int status) {
        if (!isFailureStatus(status)) {
            return false;
        }
        if (type != null && MediaType.APPLICATION_JSON_TYPE.isCompatible(type)) {
            return false;
        }
        if (type != null && "html".equalsIgnoreCase(type.getSubtype())) {
            return true;
        }
        if (entity instanceof String body) {
            String trimmed = body.stripLeading();
            return trimmed.startsWith("<!DOCTYPE") || trimmed.startsWith("<html") || trimmed.startsWith("<HTML")
                    || trimmed.isEmpty();
        }
        return entity == null;
    }

    public static void logAndRestyle(KeycloakSession session, String path, int status, MediaType type, Object entity,
            ResponseSink sink) {
        Target target = parse(path);
        if (target == null || session == null || !isFailureStatus(status)) {
            return;
        }
        RealmModel realm = realm(session, target.realm());
        IdentityProviderModel provider = realm == null ? null : realm.getIdentityProviderByAlias(target.alias());
        Chosen chosen = choose(session, provider);
        String clientId = clientId(session);
        if (!cookieNoise(session, entity)) {
            DsIdpFailureLog.log(target.alias(), target.realm(), clientId, chosen.stage(), chosen.status(), chosen.snippet());
        }
        if (!replaceWithPage(type, entity, status)) {
            return;
        }
        String name = DsIdpSnippets.displayName(target.alias(), provider == null ? null : provider.getDisplayName());
        String html = render(session, name);
        sink.replace(viewerStatus(status), html);
    }

    private static RealmModel realm(KeycloakSession session, String name) {
        RealmModel current = session.getContext().getRealm();
        if (current != null && name.equals(current.getName())) {
            return current;
        }
        return session.realms().getRealmByName(name);
    }

    private static String clientId(KeycloakSession session) {
        AuthenticationSessionModel auth = session.getContext().getAuthenticationSession();
        if (auth != null && auth.getClient() != null) {
            return auth.getClient().getClientId();
        }
        if (session.getContext().getClient() != null) {
            return session.getContext().getClient().getClientId();
        }
        return "-";
    }

    /** The provider alias in the URL of this request, or null when it is not a broker URL. */
    public static String requestedAlias(KeycloakSession session) {
        try {
            Target target = parse(session.getContext().getUri().getPath());
            return target == null ? null : target.alias();
        } catch (RuntimeException ex) {
            // Outside a request there is no URL to read.
            return null;
        }
    }

    /**
     * True when this request is a provider sending a person back: the callback
     * with a {@code code} and a {@code state} that Keycloak made. Apple posts
     * them as a form, the others put them in the query.
     */
    public static boolean returnedFromProvider(KeycloakSession session) {
        try {
            Target target = parse(session.getContext().getUri().getPath());
            if (target == null || !target.callback()) {
                return false;
            }
            if (codeAndState(session.getContext().getUri().getQueryParameters())) {
                return true;
            }
            HttpRequest request = session.getContext().getHttpRequest();
            return request != null && "POST".equalsIgnoreCase(request.getHttpMethod())
                    && codeAndState(request.getDecodedFormParameters());
        } catch (RuntimeException ex) {
            // Outside a request there is no URL to read.
            return false;
        }
    }

    private static boolean codeAndState(MultivaluedMap<String, String> parameters) {
        if (parameters == null) {
            return false;
        }
        String code = parameters.getFirst("code");
        String state = parameters.getFirst("state");
        return code != null && !code.isBlank() && state != null && KEYCLOAK_STATE.matcher(state).matches();
    }

    /**
     * Crawlers hit {@code /broker/<idp>/login} with no session cookie. Keycloak
     * fails before any upstream call, which used to fill the reviewer log. A
     * person who comes back from the provider without the cookie is not noise:
     * their sign-in is lost.
     */
    static boolean cookieNoise(KeycloakSession session, Object entity) {
        if (session != null && (!DsIdpCall.recorded(session).isEmpty() || returnedFromProvider(session))) {
            return false;
        }
        if (session != null && session.getContext() != null
                && session.getContext().getAuthenticationSession() == null) {
            return true;
        }
        if (entity instanceof String html) {
            String lower = html.toLowerCase();
            return lower.contains("cookie_not_found")
                    || lower.contains("cookie not found")
                    || lower.contains("cookienotfound");
        }
        return false;
    }

    private static Chosen choose(KeycloakSession session, IdentityProviderModel provider) {
        List<DsIdpCall> calls = DsIdpCall.recorded(session);
        if (calls.isEmpty()) {
            return new Chosen(DsIdpStages.OTHER, 0, "");
        }
        String tokenUrl = provider == null || provider.getConfig() == null ? null : provider.getConfig().get("tokenUrl");
        String userInfoUrl = provider == null || provider.getConfig() == null ? null : provider.getConfig().get("userInfoUrl");
        DsIdpCall best = calls.get(calls.size() - 1);
        String stage = DsIdpStages.stage(best.url(), tokenUrl, userInfoUrl);
        for (int i = calls.size() - 1; i >= 0; i--) {
            DsIdpCall call = calls.get(i);
            String candidate = DsIdpStages.stage(call.url(), tokenUrl, userInfoUrl);
            if (!DsIdpStages.OTHER.equals(candidate)) {
                best = call;
                stage = candidate;
                break;
            }
        }
        return new Chosen(stage, best.status(), DsIdpSnippets.snippet(best.body()));
    }

    private static String render(KeycloakSession session, String providerName) {
        try {
            AuthenticationSessionModel auth = session.getContext().getAuthenticationSession();
            if (auth != null && session.getContext().getClient() == null && auth.getClient() != null) {
                session.getContext().setClient(auth.getClient());
            }
            LoginFormsProvider forms = session.getProvider(LoginFormsProvider.class);
            if (auth != null) {
                forms.setAuthenticationSession(auth);
            }
            forms.setAttribute("dsIdpFailure", Boolean.TRUE);
            if (providerName != null && !providerName.isBlank()) {
                forms.setAttribute("dsIdpDisplayName", providerName);
            }
            forms.setError("identityProviderUnexpectedErrorMessage");
            Response page = forms.createErrorPage(Response.Status.BAD_REQUEST);
            if (page.getEntity() instanceof String html && html.contains("ds-idp-failure")) {
                return html;
            }
        } catch (RuntimeException ex) {
            // The fallback below still returns a page. The theme error is already logged by Keycloak.
        }
        return fallback(session, providerName);
    }

    static String fallback(KeycloakSession session, String providerName) {
        String restart = "#";
        try {
            RealmModel realm = session.getContext().getRealm();
            URI base = session.getContext().getUri().getBaseUri();
            if (realm != null && base != null) {
                restart = Urls.realmLoginRestartPage(base, realm.getName(), false).toString();
            }
        } catch (RuntimeException ex) {
            restart = "#";
        }
        String sentence = DsIdpSnippets.html(DsIdpSnippets.sentence(providerName));
        String href = DsIdpSnippets.html(restart);
        return "<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                + "<title>Couldn't sign you in</title></head><body><main>"
                + "<h1>Couldn't sign you in</h1><p id=\"ds-idp-failure\">" + sentence + "</p>"
                + "<p><a id=\"loginRestartLink\" href=\"" + href + "\">Back to sign in</a></p>"
                + "</main></body></html>";
    }

    public interface ResponseSink {
        void replace(int status, String html);
    }

    private record Chosen(String stage, int status, String snippet) {
    }

}
