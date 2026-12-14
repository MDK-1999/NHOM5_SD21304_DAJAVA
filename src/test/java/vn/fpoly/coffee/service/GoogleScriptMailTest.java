package vn.fpoly.coffee.service;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicReference;
import jakarta.mail.MessagingException;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

class GoogleScriptMailTest {
    private static final String SECRET = "a".repeat(64);
    private static final HttpClient CLIENT = HttpClient.newHttpClient();

    @Test
    void signsTheUtf8RecoveryMessage() throws Exception {
        var posted = new AtomicReference<JsonObject>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                var data = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                posted.set(JsonParser.parseString(data).getAsJsonObject());
                byte[] response = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        server.start();
        try {
            GoogleScriptMail.send(CLIENT, endpoint(server), SECRET, "qa@example.test", "Mã khôi phục mật khẩu", "Mã dùng thử");
            String payload = posted.get().get("payload").getAsString();
            var parsed = JsonParser.parseString(payload).getAsJsonObject();
            assertEquals("qa@example.test", parsed.get("to").getAsString());
            assertEquals("Mã dùng thử", parsed.get("body").getAsString());
            assertTrue(parsed.get("nonce").getAsString().matches("[A-Za-z0-9_-]{16}"));
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            assertEquals(HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8))),
                posted.get().get("signature").getAsString());
            assertFalse(posted.get().toString().contains(SECRET));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectsMissingDeliveryResultAndSignInRedirect() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                if (exchange.getRequestURI().getPath().endsWith("login")) {
                    exchange.getResponseHeaders().add("Location", "https://accounts.google.com/");
                    exchange.sendResponseHeaders(302, -1);
                } else {
                    byte[] response = "{}".getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(200, response.length);
                    exchange.getResponseBody().write(response);
                }
            }
        });
        server.start();
        try {
            for (String path : new String[]{"missing", "login"}) {
                assertThrows(MessagingException.class, () -> GoogleScriptMail.send(CLIENT, endpoint(server).resolve(path),
                    SECRET, "qa@example.test", "Mã khôi phục mật khẩu", "Mã dùng thử"));
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void onlyAcceptsAWebAppDeploymentAndStrongSecret() {
        assertTrue(GoogleScriptMail.validSettings("https://script.google.com/macros/s/example_ID/exec", SECRET));
        assertFalse(GoogleScriptMail.validSettings("https://script.google.com/macros/s/example_ID/dev", SECRET));
        assertFalse(GoogleScriptMail.validSettings("https://script.google.com/macros/s/example_ID/exec", "short"));
    }

    private static URI endpoint(HttpServer server) {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
    }
}
