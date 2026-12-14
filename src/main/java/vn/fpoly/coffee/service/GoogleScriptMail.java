package vn.fpoly.coffee.service;

import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.regex.Pattern;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import vn.fpoly.coffee.util.JdbcUtil;
import vn.fpoly.coffee.util.PasswordUtil;

final class GoogleScriptMail {
    private static final Pattern DEPLOYMENT = Pattern.compile("https://script\\.google\\.com/macros/s/[A-Za-z0-9_-]+/exec");
    private static final Pattern SECRET = Pattern.compile("[a-f0-9]{64}");
    private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private GoogleScriptMail() {}

    static boolean validSettings(String url, String secret) {
        return DEPLOYMENT.matcher(url).matches() && SECRET.matcher(secret).matches();
    }

    static void send(String url, String secret, String to, String subject, String body) throws MessagingException {
        if (!validSettings(url, secret)) throw new MessagingException("Google Apps Script settings are invalid");
        send(CLIENT, URI.create(url), secret, to, subject, body);
    }

    static void send(HttpClient client, URI endpoint, String secret, String to, String subject, String body)
            throws MessagingException {
        String address = new InternetAddress(to, true).getAddress();
        String payload = JdbcUtil.JSON.toJson(Map.of("to", address, "subject", subject, "body", body,
            "issuedAt", Instant.now().getEpochSecond(), "nonce", PasswordUtil.randomToken(12)));
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String signature = HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
            String message = JdbcUtil.JSON.toJson(Map.of("payload", payload, "signature", signature));
            var request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(message)).build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 302 || response.statusCode() == 303) {
                var resultUrl = URI.create(response.headers().firstValue("Location").orElse(""));
                if (!"https".equals(resultUrl.getScheme()) || !"script.googleusercontent.com".equals(resultUrl.getHost())
                        || resultUrl.getUserInfo() != null || resultUrl.getPort() != -1)
                    throw new MessagingException("Google Apps Script did not return a delivery result");
                var resultRequest = HttpRequest.newBuilder(resultUrl).timeout(Duration.ofSeconds(5)).GET().build();
                response = client.send(resultRequest, HttpResponse.BodyHandlers.ofString());
            }
            var result = response.statusCode() == 200 ? JsonParser.parseString(response.body()) : null;
            var accepted = result != null && result.isJsonObject() ? result.getAsJsonObject().get("ok") : null;
            if (accepted == null || !accepted.isJsonPrimitive() || !accepted.getAsJsonPrimitive().isBoolean() || !accepted.getAsBoolean())
                throw new MessagingException("Google Apps Script did not accept the email");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new MessagingException("Google Apps Script request interrupted", ex);
        } catch (IOException | GeneralSecurityException | JsonParseException | IllegalStateException | IllegalArgumentException ex) {
            throw new MessagingException("Google Apps Script request failed", ex);
        }
    }
}
