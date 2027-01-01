package com.fraudwallet.fraud.support;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;

/**
 * A tiny stand-in for model-service, so tests need no Python. It answers POST /score with a score
 * we choose, can be switched "down", and remembers the requests it received.
 */
public class FakeModelService implements AutoCloseable {

    private final HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final AtomicInteger calls = new AtomicInteger();
    private volatile double score = 0.10;
    private volatile boolean down = false;

    public FakeModelService() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/score", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            calls.incrementAndGet();
            requests.add(body);
            byte[] answer;
            int status;
            if (down) {
                status = 503;
                answer = "{\"detail\":\"down\"}".getBytes(StandardCharsets.UTF_8);
            } else {
                status = 200;
                answer = ("{\"score\":" + score + ",\"modelVersion\":\"fake-1\","
                        + "\"reasons\":[{\"feature\":\"amount\",\"impact\":0.5}]}").getBytes(StandardCharsets.UTF_8);
            }
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
        server.createContext("/model", exchange -> {
            byte[] answer;
            int status;
            if (down) {
                status = 503;
                answer = "{\"detail\":\"down\"}".getBytes(StandardCharsets.UTF_8);
            } else {
                status = 200;
                answer = ("{\"modelVersion\":\"fake-1\",\"type\":\"fake logistic regression\","
                        + "\"features\":[\"amount\"],"
                        + "\"metrics\":{\"roc_auc\":0.9,\"at_threshold\":[{\"threshold\":0.8,\"precision\":0.97}]},"
                        + "\"trainedOn\":\"synthetic data\",\"evaluation\":\"offline\"}").getBytes(StandardCharsets.UTF_8);
            }
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, answer.length);
            exchange.getResponseBody().write(answer);
            exchange.close();
        });
        server.start();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public void answerWithScore(double score) {
        this.score = score;
    }

    public void goDown() {
        this.down = true;
    }

    public void comeBack() {
        this.down = false;
    }

    public int calls() {
        return calls.get();
    }

    public List<String> requests() {
        return requests;
    }

    public void reset() {
        calls.set(0);
        requests.clear();
        score = 0.10;
        down = false;
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
