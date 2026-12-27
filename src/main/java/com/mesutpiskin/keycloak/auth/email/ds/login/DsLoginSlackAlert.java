package com.mesutpiskin.keycloak.auth.email.ds.login;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Posts login alerts to Slack. Every failure is swallowed so a webhook problem
 * cannot affect a login. A blank webhook stays in stats-only mode.
 */
public final class DsLoginSlackAlert {

    @FunctionalInterface
    public interface Poster {
        void post(String webhook, String jsonBody) throws Exception;
    }

    private final String webhook;
    private final Poster poster;
    private final Executor executor;

    public DsLoginSlackAlert(String webhook) {
        this(webhook, DsLoginSlackAlert::httpPost, Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "ds-login-slack");
            thread.setDaemon(true);
            return thread;
        }));
    }

    DsLoginSlackAlert(String webhook, Poster poster, Executor executor) {
        this.webhook = webhook == null ? "" : webhook.trim();
        this.poster = poster;
        this.executor = executor;
    }

    public boolean statsOnly() {
        return webhook.isBlank();
    }

    public void send(String text) {
        if (statsOnly() || text == null || text.isBlank()) {
            return;
        }
        String body = "{\"text\":" + DsLoginJson.quote(escape(text)) + "}";
        try {
            executor.execute(() -> postQuietly(body));
        } catch (RuntimeException ignored) {
            // A rejected task must not affect the caller.
        }
    }

    /** Slack reads {@code <!channel>} as a ping and {@code <url|text>} as a link. */
    static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    void postQuietly(String body) {
        try {
            poster.post(webhook, body);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (Exception ignored) {
            // Slack is best-effort.
        }
    }

    static void httpPost(String webhook, String jsonBody) throws Exception {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        HttpRequest request = HttpRequest.newBuilder(URI.create(webhook))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                .build();
        client.send(request, HttpResponse.BodyHandlers.discarding());
    }
}
