package com.mesutpiskin.keycloak.auth.email.ds.login;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DsLoginSlackAlertTest {

    @Test
    void blankWebhookIsStatsOnlyAndDoesNotPost() {
        AtomicInteger posts = new AtomicInteger();
        DsLoginSlackAlert alert = new DsLoginSlackAlert("  ", (webhook, body) -> posts.incrementAndGet(), Runnable::run);
        assertTrue(alert.statsOnly());
        alert.send("should not post");
        assertEquals(0, posts.get());
    }

    @Test
    void posterExceptionsAreSwallowed() throws Exception {
        CountDownLatch ran = new CountDownLatch(1);
        DsLoginSlackAlert alert = new DsLoginSlackAlert("https://hooks.slack.test/example", (webhook, body) -> {
            ran.countDown();
            throw new IllegalStateException("slack down");
        }, Runnable::run);
        alert.send("Keycloak login alert");
        assertTrue(ran.await(2, TimeUnit.SECONDS));
    }

    @Test
    void asyncHttpFailureDoesNotThrowToTheCaller() {
        DsLoginSlackAlert alert = new DsLoginSlackAlert("http://127.0.0.1:1/no-slack");
        alert.send("Keycloak login alert");
    }

    @Test
    void slackMarkupInAnAlertIsPlainText() {
        List<String> bodies = new ArrayList<>();
        DsLoginSlackAlert alert = new DsLoginSlackAlert("https://hooks.slack.test/example",
                (webhook, body) -> bodies.add(body), Runnable::run);
        alert.send("failures for <!channel> & <https://evil.example|you>");
        assertEquals("{\"text\":\"failures for &lt;!channel&gt; &amp; &lt;https://evil.example|you&gt;\"}", bodies.get(0));
    }

    @Test
    void successfulPostSendsJsonText() {
        List<String> bodies = new ArrayList<>();
        DsLoginSlackAlert alert = new DsLoginSlackAlert("https://hooks.slack.test/example",
                (webhook, body) -> bodies.add(body), Runnable::run);
        alert.send("rule A fired");
        assertEquals(1, bodies.size());
        assertTrue(bodies.get(0).contains("rule A fired"));
        assertTrue(bodies.get(0).startsWith("{\"text\":"));
    }
}
