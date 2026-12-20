// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.core.sharing.FirebaseSession;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static java.nio.charset.StandardCharsets.UTF_8;

/** Google desktop OAuth for the Pilot account. Firebase consumes the ID token and owns the session. */
final class GoogleDesktopSignIn {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Base64.Encoder BASE64 = Base64.getUrlEncoder().withoutPadding();
    private static final URI TOKEN = URI.create("https://oauth2.googleapis.com/token");
    private final String clientId;
    private final String clientSecret;
    private final FirebaseSession.Http http;

    GoogleDesktopSignIn(String clientId, String clientSecret, FirebaseSession.Http http) {
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.http = http;
    }

    /** Missing or invalid local configuration leaves GitHub and QR pairing available. */
    static GoogleDesktopSignIn load(Path config) {
        try {
            JsonNode client = JSON.readTree(Files.readString(config.resolve("google-desktop.json"))).path("installed");
            String id = client.path("client_id").asText("");
            String secret = client.path("client_secret").asText("");
            if (!"botmaker-pilot".equals(client.path("project_id").asText())
                    || !id.endsWith(".apps.googleusercontent.com") || secret.isBlank()) return null;
            return new GoogleDesktopSignIn(id, secret, FirebaseSession.Http.jdk());
        } catch (IOException ignored) {
            return null;
        }
    }

    CompletableFuture<String> start(Consumer<String> open) {
        String state = random();
        String verifier = random();
        HttpServer server;
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            return CompletableFuture.failedFuture(new IllegalStateException("Could not start Google sign-in."));
        }
        String redirect = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
        CompletableFuture<String> code = new CompletableFuture<>();
        server.setExecutor(Thread::startVirtualThread);
        server.createContext("/", request -> receive(request, state, code));
        server.start();
        code.orTimeout(3, TimeUnit.MINUTES).whenComplete((value, error) -> server.stop(0));
        CompletableFuture<String> token = code.thenCompose(value -> exchange(value, verifier, redirect));
        token.whenComplete((value, error) -> {
            if (token.isCancelled()) code.cancel(false);
        });
        try {
            open.accept("https://accounts.google.com/o/oauth2/v2/auth?response_type=code&scope=openid+email+profile"
                    + "&client_id=" + encode(clientId) + "&redirect_uri=" + encode(redirect)
                    + "&state=" + state + "&code_challenge_method=S256&code_challenge=" + challenge(verifier));
        } catch (RuntimeException e) {
            code.completeExceptionally(new IllegalStateException("Could not open the browser."));
        }
        return token;
    }

    private static void receive(HttpExchange request, String state, CompletableFuture<String> code) throws IOException {
        String value;
        try (request) {
            URI uri = request.getRequestURI();
            Map<String, String> fields = fields(uri.getRawQuery());
            boolean valid = "GET".equals(request.getRequestMethod()) && "/".equals(uri.getRawPath())
                    && state.equals(fields.get("state")) && !code.isDone();
            value = fields.getOrDefault("code", "");
            boolean hasCode = !value.isBlank();
            if (!valid || hasCode == fields.containsKey("error")) {
                request.sendResponseHeaders(400, -1);
                return;
            }
            byte[] message = "Return to BotMaker Studio. You can close this tab.".getBytes(UTF_8);
            request.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
            request.getResponseHeaders().set("Cache-Control", "no-store");
            request.getResponseHeaders().set("Referrer-Policy", "no-referrer");
            request.sendResponseHeaders(200, message.length);
            request.getResponseBody().write(message);
        }
        if (value.isBlank()) code.completeExceptionally(new IllegalStateException("Google sign-in was cancelled."));
        else code.complete(value);
    }

    private static Map<String, String> fields(String query) {
        if (query == null) return Map.of();
        Map<String, String> fields = new HashMap<>();
        for (String pair : query.split("&")) {
            String[] parts = pair.split("=", 2);
            if (parts.length != 2 || fields.put(parts[0], URLDecoder.decode(parts[1], UTF_8)) != null) return Map.of();
        }
        return fields;
    }

    private CompletableFuture<String> exchange(String code, String verifier, String redirect) {
        String body = "grant_type=authorization_code&client_id=" + encode(clientId)
                + "&client_secret=" + encode(clientSecret) + "&redirect_uri=" + encode(redirect)
                + "&code=" + encode(code) + "&code_verifier=" + verifier;
        return http.post(TOKEN, "application/x-www-form-urlencoded", body).thenApply(response -> {
            if (response.status() == 200) {
                try {
                    String token = JSON.readTree(response.body()).path("id_token").asText("");
                    if (!token.isBlank()) return token;
                } catch (IOException ignored) {
                    // Never include the response or parse exception in UI errors.
                }
            }
            throw new IllegalStateException("Google did not return an ID token.");
        });
    }

    private static String random() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return BASE64.encodeToString(bytes);
    }

    private static String challenge(String verifier) {
        try {
            return BASE64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, UTF_8);
    }
}
