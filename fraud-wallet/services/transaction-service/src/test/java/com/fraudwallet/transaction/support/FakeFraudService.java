package com.fraudwallet.transaction.support;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.HttpServer;

/**
 * A pretend fraud-service for tests: a real HTTP server on a random local port answering
 * POST /internal/check with what the test chose (a decision, an error, or a slow answer).
 */
public final class FakeFraudService implements AutoCloseable {

    /** One request received: the shared-secret header it carried, and its JSON body. */
    public record Received(String secretHeader, String body) {
    }

    private final HttpServer server;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final List<Received> received = new CopyOnWriteArrayList<>();

    private volatile int status = 200;
    private volatile String body = "{\"decision\":\"ALLOW\",\"rules\":[]}";
    private volatile long delayMs = 0;

    // Events delivered by the outbox poller (POST /internal/events/transfer-completed).
    private final List<String> events = new CopyOnWriteArrayList<>();
    private volatile int eventStatus = 200;

    public FakeFraudService() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException("Could not start the fake fraud-service", e);
        }
        server.createContext("/internal/check", exchange -> {
            String requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            received.add(new Received(exchange.getRequestHeaders().getFirst("X-Internal-Auth"), requestBody));
            try {
                if (delayMs > 0) {
                    Thread.sleep(delayMs);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            try {
                exchange.sendResponseHeaders(status, payload.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(payload);
                }
            } catch (IOException clientGaveUp) {
                // The caller timed out and closed the connection: that is exactly what some tests want.
            }
        });
        server.createContext("/internal/events/transfer-completed", exchange -> {
            String requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            int answer = eventStatus;
            if (answer < 300) {
                events.add(requestBody);
            }
            byte[] payload = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(answer, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        server.setExecutor(executor);
        server.start();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** Answer 200 with this decision. */
    public void answer(String decision) {
        this.status = 200;
        this.body = "{\"decision\":\"" + decision + "\",\"rules\":[]}";
    }

    /** Answer with this HTTP status and body. */
    public void answerWith(int status, String body) {
        this.status = status;
        this.body = body;
    }

    /** Wait this long before answering. */
    public void delay(long millis) {
        this.delayMs = millis;
    }

    /** Answer the event endpoint with this HTTP status (2xx means the event was accepted and is recorded). */
    public void answerEvents(int status) {
        this.eventStatus = status;
    }

    /** The bodies of the events accepted so far. */
    public List<String> events() {
        return events;
    }

    public void reset() {
        answer("ALLOW");
        delayMs = 0;
        received.clear();
        events.clear();
        eventStatus = 200;
    }

    public List<Received> received() {
        return received;
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }
}
