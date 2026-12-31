package com.fraudwallet.fraud.support;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.sun.net.httpserver.HttpServer;

/**
 * A tiny stand-in for transaction-service, so tests need no second application. It answers
 * POST /internal/transfers/{id}/release and /reject, answers with a status we choose, and remembers
 * every call (path and the secret header it carried).
 */
public class FakeTransactionService implements AutoCloseable {

    public record Call(String path, String secretHeader) {
    }

    private final HttpServer server;
    private final List<Call> calls = new CopyOnWriteArrayList<>();
    private volatile int status = 200;

    public FakeTransactionService() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/internal/transfers/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            calls.add(new Call(exchange.getRequestURI().getPath(), exchange.getRequestHeaders().getFirst("X-Internal-Auth")));
            byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** Answer every call with this HTTP status (200 = fine, 409 = not held, 404 = unknown, 503 = down). */
    public void answerWith(int status) {
        this.status = status;
    }

    public List<Call> calls() {
        return calls;
    }

    public void reset() {
        calls.clear();
        status = 200;
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
