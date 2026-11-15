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
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * A pretend account-service for tests: a real HTTP server on a random local port, whose answers
 * the test controls (success, refusal, error, slowness). It records every call it receives.
 * This lets us test the real HTTP client, timeouts and retries without the real service.
 */
public final class FakeAccountService implements AutoCloseable {

    private static final Pattern OPERATION_ID = Pattern.compile("\"operationId\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern AMOUNT = Pattern.compile("\"amount\"\\s*:\\s*([0-9.]+)");

    /** One request received: its path, and its JSON body. */
    public record RecordedCall(String path, String body) {

        public boolean isDebit() {
            return path.endsWith("/debit");
        }

        public String operationId() {
            Matcher matcher = OPERATION_ID.matcher(body);
            return matcher.find() ? matcher.group(1) : null;
        }
    }

    /** What to answer. A null body means "answer with a plausible success". */
    public record FakeResponse(int status, String body, long delayMs) {

        public static FakeResponse success() {
            return new FakeResponse(200, null, 0);
        }

        public static FakeResponse status(int status, String body) {
            return new FakeResponse(status, body, 0);
        }

        public static FakeResponse unavailable() {
            return status(503, "{}");
        }

        public static FakeResponse rejected(int status, String code) {
            return status(status, "{\"code\":\"" + code + "\"}");
        }

        public FakeResponse after(long millis) {
            return new FakeResponse(status, body, millis);
        }
    }

    private static final Function<RecordedCall, FakeResponse> ALWAYS_SUCCEED = call -> FakeResponse.success();

    private final HttpServer server;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final List<RecordedCall> calls = new CopyOnWriteArrayList<>();
    private volatile Function<RecordedCall, FakeResponse> behaviour = ALWAYS_SUCCEED;

    public FakeAccountService() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot start the fake account service", e);
        }
        server.createContext("/", this::handle);
        server.setExecutor(executor);
        server.start();
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + port();
    }

    /** Decide the answer for each call. */
    public void behave(Function<RecordedCall, FakeResponse> newBehaviour) {
        this.behaviour = newBehaviour;
    }

    /** Answer every call the same way. */
    public void alwaysAnswer(FakeResponse response) {
        behave(call -> response);
    }

    /** Back to "everything succeeds", and forget the recorded calls. */
    public void reset() {
        behaviour = ALWAYS_SUCCEED;
        calls.clear();
    }

    public List<RecordedCall> calls() {
        return List.copyOf(calls);
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            RecordedCall call = new RecordedCall(exchange.getRequestURI().getPath(), body);
            calls.add(call);

            FakeResponse response = behaviour.apply(call);
            if (response.delayMs() > 0) {
                sleep(response.delayMs());
            }
            byte[] payload = (response.body() != null ? response.body() : echo(call)).getBytes(StandardCharsets.UTF_8);

            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(response.status(), payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        } catch (IOException clientGaveUp) {
            // The client may already have timed out and closed the connection. That is expected.
        }
    }

    private static String echo(RecordedCall call) {
        Matcher operationId = OPERATION_ID.matcher(call.body());
        Matcher amount = AMOUNT.matcher(call.body());
        String[] parts = call.path().split("/"); // "", internal, accounts, {id}, {debit|credit}
        String accountId = parts.length > 3 ? parts[3] : "";
        String type = call.isDebit() ? "DEBIT" : "CREDIT";
        return "{\"operationId\":\"" + (operationId.find() ? operationId.group(1) : "") + "\","
                + "\"accountId\":\"" + accountId + "\","
                + "\"type\":\"" + type + "\","
                + "\"amount\":" + (amount.find() ? amount.group(1) : "0") + ","
                + "\"balanceAfter\":100.00,"
                + "\"createdAt\":\"2026-11-15T10:00:00Z\","
                + "\"replayed\":false}";
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
