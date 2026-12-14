package vn.fpoly.coffee.service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import vn.fpoly.coffee.util.JdbcUtil;

final class BrevoMail {
    private static final URI ENDPOINT = URI.create("https://api.brevo.com/v3/smtp/email");
    private static final HttpClient CLIENT = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5)).build();

    private BrevoMail() {}

    static void send(String apiKey, String from, String to, String subject, String body) throws MessagingException {
        send(CLIENT, ENDPOINT, apiKey, from, to, subject, body);
    }

    static void send(HttpClient client, URI endpoint, String apiKey, String from, String to, String subject, String body)
            throws MessagingException {
        String sender = new InternetAddress(from, true).getAddress();
        String recipient = new InternetAddress(to, true).getAddress();
        String json = JdbcUtil.JSON.toJson(Map.of(
            "sender", Map.of("email", sender, "name", "Cà phê FPOLY"),
            "to", List.of(Map.of("email", recipient)),
            "subject", "Cà phê FPOLY - " + subject,
            "textContent", body));

        try {
            var request = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(8))
                .header("Content-Type", "application/json")
                .header("api-key", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
            var response = client.send(request, HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() != 201) {
                throw new MessagingException("Mail provider returned HTTP " + response.statusCode());
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new MessagingException("Email request interrupted", ex);
        } catch (IOException | IllegalArgumentException ex) {
            throw new MessagingException("Email request failed", ex);
        }
    }
}
