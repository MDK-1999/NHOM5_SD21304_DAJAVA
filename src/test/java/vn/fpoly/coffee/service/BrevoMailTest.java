package vn.fpoly.coffee.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import jakarta.mail.MessagingException;
import org.junit.jupiter.api.Test;

class BrevoMailTest {
    private static final HttpClient CLIENT = HttpClient.newHttpClient();

    @Test
    void sendsOneRecipientWithUtf8TextAndApiKey() throws Exception {
        var payload = new AtomicReference<JsonObject>();
        var method = new AtomicReference<String>();
        var key = new AtomicReference<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v3/smtp/email", exchange -> {
            try (exchange) {
                method.set(exchange.getRequestMethod());
                key.set(exchange.getRequestHeaders().getFirst("api-key"));
                String json = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                payload.set(JsonParser.parseString(json).getAsJsonObject());
                exchange.sendResponseHeaders(201, -1);
            }
        });
        server.start();
        try {
            BrevoMail.send(CLIENT, endpoint(server), "local-test-key", "sender@example.test", "recipient@example.test",
                "Mã khôi phục mật khẩu", "Mã khôi phục của bạn\nTEST123");
            assertEquals("POST", method.get());
            assertEquals("local-test-key", key.get());
            assertEquals("sender@example.test", payload.get().getAsJsonObject("sender").get("email").getAsString());
            assertEquals(1, payload.get().getAsJsonArray("to").size());
            assertEquals("recipient@example.test", payload.get().getAsJsonArray("to").get(0)
                .getAsJsonObject().get("email").getAsString());
            assertEquals("Cà phê FPOLY - Mã khôi phục mật khẩu", payload.get().get("subject").getAsString());
            assertEquals("Mã khôi phục của bạn\nTEST123", payload.get().get("textContent").getAsString());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void reportsAProviderRejectionAsDeliveryFailure() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v3/smtp/email", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                exchange.sendResponseHeaders(429, -1);
            }
        });
        server.start();
        try {
            assertThrows(MessagingException.class, () -> BrevoMail.send(CLIENT, endpoint(server), "local-test-key",
                "sender@example.test", "recipient@example.test", "Mật khẩu tạm thời", "TEST123"));
        } finally {
            server.stop(0);
        }
    }

    private static URI endpoint(HttpServer server) {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v3/smtp/email");
    }
}
