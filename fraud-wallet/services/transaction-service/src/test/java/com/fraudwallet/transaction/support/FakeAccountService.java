package com.fraudwallet.transaction.support;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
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

    /** The user the fake treats as the owner of any account nobody registered (null: unknown accounts are 404). */
    public static final UUID TEST_USER = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

    // Ownership lookups (GET /internal/accounts/{id}) are answered separately and are NOT recorded
    // in calls(), so tests that count debit/credit calls are not disturbed.
    private final Map<UUID, UUID> owners = new ConcurrentHashMap<>();
    private volatile UUID defaultOwner = TEST_USER;
    private volatile int lookupFailureStatus = 0;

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

    /** Back to "everything succeeds", and forget the recorded calls and ownership settings. */
    public void reset() {
        behaviour = ALWAYS_SUCCEED;
        calls.clear();
        owners.clear();
        defaultOwner = TEST_USER;
        lookupFailureStatus = 0;
    }

    /** Declare who owns an account. */
    public void registerOwner(UUID accountId, UUID ownerId) {
        owners.put(accountId, ownerId);
    }

    /** Owner of every account not registered; null means such accounts do not exist (404). */
    public void defaultOwner(UUID ownerId) {
        this.defaultOwner = ownerId;
    }

    /** Make ownership lookups fail with this HTTP status (0 = work normally). */
    public void failLookups(int status) {
        this.lookupFailureStatus = status;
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
            if (isOwnershipLookup(exchange)) {
                answerLookup(exchange);
                return;
            }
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

    private static boolean isOwnershipLookup(HttpExchange exchange) {
        String[] parts = exchange.getRequestURI().getPath().split("/"); // "", internal, accounts, {id}
        return "GET".equals(exchange.getRequestMethod()) && parts.length == 4 && "accounts".equals(parts[2]);
    }

    private void answerLookup(HttpExchange exchange) throws IOException {
        String idText = exchange.getRequestURI().getPath().split("/")[3];
        UUID id = UUID.fromString(idText);
        UUID owner = owners.getOrDefault(id, defaultOwner);
        int status = lookupFailureStatus != 0 ? lookupFailureStatus : (owner == null ? 404 : 200);
        String json = status == 200
                ? "{\"id\":\"" + id + "\",\"ownerId\":\"" + owner + "\",\"status\":\"ACTIVE\"}"
                : "{}";
        byte[] payload = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, payload.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(payload);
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
