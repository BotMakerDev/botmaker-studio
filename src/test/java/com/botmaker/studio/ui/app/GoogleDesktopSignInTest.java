// SPDX-FileCopyrightText: 2026 LiQiyeDev
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package com.botmaker.studio.ui.app;

import com.botmaker.core.sharing.FirebaseSession.Http;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

class GoogleDesktopSignInTest {
    @TempDir Path config;

    @Test
    void localFirebaseKeyIsOptional() throws Exception {
        assertNull(BotMakerAccountBar.localSession(config));
        Path file = config.resolve("firebase-api-key.txt");
        Files.writeString(file, "  ");
        assertNull(BotMakerAccountBar.localSession(config));
        Files.writeString(file, "fixture\n");
        assertNotNull(BotMakerAccountBar.localSession(config));
    }

    @Test
    void onlyThePilotDesktopClientEnablesGoogle() throws Exception {
        assertNull(GoogleDesktopSignIn.load(config));
        Path file = config.resolve("google-desktop.json");
        Files.writeString(file, "broken");
        assertNull(GoogleDesktopSignIn.load(config));
        String client = """
                {"installed":{"project_id":"botmaker-pilot","client_id":"test.apps.googleusercontent.com",
                "client_secret":"fixture"}}
                """;
        Files.writeString(file, client.replace("installed", "web"));
        assertNull(GoogleDesktopSignIn.load(config));
        Files.writeString(file, client.replace("botmaker-pilot", "other"));
        assertNull(GoogleDesktopSignIn.load(config));
        Files.writeString(file, client);
        assertNotNull(GoogleDesktopSignIn.load(config));
    }

    @Test
    void onlyMatchingCallbackExchangesCodeWithOriginalRedirectAndVerifier() throws Exception {
        var browser = new AtomicReference<String>();
        var exchange = new AtomicReference<String>();
        var google = new GoogleDesktopSignIn("client", "fixture", (uri, type, body) -> {
            assertEquals("https://oauth2.googleapis.com/token", uri.toString());
            exchange.set(body);
            return CompletableFuture.completedFuture(new Http.Response(200, "{\"id_token\":\"google-id\"}"));
        });
        var token = google.start(browser::set);
        try {
            URI url = URI.create(browser.get());
            assertEquals("accounts.google.com", url.getHost());
            assertFalse(browser.get().contains("fixture"));
            var request = params(url.getRawQuery());
            String redirect = request.get("redirect_uri");
            assertEquals("127.0.0.1", URI.create(redirect).getHost());
            assertEquals(400, visit(redirect + "?state=wrong&code=ignored"));
            assertEquals(400, visit(redirect + "?state=" + request.get("state") + "&code=a&code=b"));
            assertNull(exchange.get());
            assertEquals(200, visit(redirect + "?state=" + request.get("state") + "&code=a%2Bb"));
            assertEquals("google-id", token.get(5, TimeUnit.SECONDS));
            var form = params(exchange.get());
            assertEquals("a+b", form.get("code"));
            assertEquals(redirect, form.get("redirect_uri"));
            assertEquals("S256", request.get("code_challenge_method"));
            assertEquals(request.get("code_challenge"), Base64.getUrlEncoder().withoutPadding().encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(form.get("code_verifier").getBytes(UTF_8))));
        } finally {
            token.cancel(true);
        }
    }

    @Test
    void cancelClosesListener() throws Exception {
        var browser = new AtomicReference<String>();
        var google = new GoogleDesktopSignIn("client", "fixture", (uri, type, body) -> fail());
        var token = google.start(browser::set);
        token.cancel(false);
        String redirect = params(URI.create(browser.get()).getRawQuery()).get("redirect_uri");
        assertThrows(java.io.IOException.class, () -> visit(redirect));
    }

    @Test
    void malformedResponseIsNeverIncludedInFailure() throws Exception {
        var browser = new AtomicReference<String>();
        var google = new GoogleDesktopSignIn("client", "fixture", (uri, type, body) ->
                CompletableFuture.completedFuture(new Http.Response(200, "invalid secret response")));
        var token = google.start(browser::set);
        try {
            var request = params(URI.create(browser.get()).getRawQuery());
            visit(request.get("redirect_uri") + "?state=" + request.get("state") + "&code=abc");
            var failure = assertThrows(ExecutionException.class, () -> token.get(5, TimeUnit.SECONDS));
            assertEquals("Google did not return an ID token.", failure.getCause().getMessage());
        } finally {
            token.cancel(true);
        }
    }

    @Test
    void declinedConsentDoesNotExchangeAnything() throws Exception {
        var browser = new AtomicReference<String>();
        var google = new GoogleDesktopSignIn("client", "fixture", (uri, type, body) -> fail());
        var token = google.start(browser::set);
        try {
            var request = params(URI.create(browser.get()).getRawQuery());
            visit(request.get("redirect_uri") + "?state=" + request.get("state") + "&error=access_denied");
            var failure = assertThrows(ExecutionException.class, () -> token.get(5, TimeUnit.SECONDS));
            assertEquals("Google sign-in was cancelled.", failure.getCause().getMessage());
        } finally {
            token.cancel(true);
        }
    }

    private static int visit(String url) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(url)).build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private static Map<String, String> params(String query) {
        Map<String, String> fields = new HashMap<>();
        for (String pair : query.split("&")) {
            String[] parts = pair.split("=", 2);
            fields.put(parts[0], URLDecoder.decode(parts[1], UTF_8));
        }
        return fields;
    }
}
