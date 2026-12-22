package com.wheelshiftpro.service.push;

import com.sun.net.httpserver.HttpServer;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Against a local stand-in for Google's token and messaging endpoints; nothing leaves the machine. */
@DisplayName("FcmPushSender")
class FcmPushSenderTest {

    private HttpServer server;
    private String base;
    private KeyPair keys;
    private FcmPushSender sender;
    private final List<String> tokenRequests = new ArrayList<>();
    private final List<String> messages = new ArrayList<>();
    private final List<String> authorizations = new ArrayList<>();
    private volatile int status = 200;
    private volatile String answer = "{\"name\":\"projects/demo/messages/1\"}";

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        base = "http://" + server.getAddress().getAddress().getHostAddress() + ":" + server.getAddress().getPort();
        server.createContext("/token", exchange -> {
            tokenRequests.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, 200, "{\"access_token\":\"at-" + tokenRequests.size() + "\",\"expires_in\":3600}");
        });
        server.createContext("/v1/projects/demo/messages:send", exchange -> {
            authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
            messages.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, status, answer);
        });
        server.start();

        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keys = generator.generateKeyPair();
        String pem = "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(keys.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----\n";
        sender = new FcmPushSender(RestClient.create(),
                new FcmPushSender.ServiceAccount("demo", "push@demo.test", pem, base + "/token"), base);
    }

    private static void respond(com.sun.net.httpserver.HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private PushSender.Result send() {
        return sender.send("phone-token", "Title", "Body", Map.of("entityId", "9"));
    }

    @Test
    @DisplayName("signs in with the service account once and sends title, body and data to the phone")
    void delivers() {
        assertThat(send()).isEqualTo(PushSender.Result.DELIVERED);
        assertThat(send()).isEqualTo(PushSender.Result.DELIVERED);

        assertThat(tokenRequests).hasSize(1);
        String form = URLDecoder.decode(tokenRequests.get(0), StandardCharsets.UTF_8);
        assertThat(form).contains("grant_type=urn:ietf:params:oauth:grant-type:jwt-bearer");
        Claims claims = Jwts.parser().verifyWith(keys.getPublic()).build()
                .parseSignedClaims(form.substring(form.indexOf("assertion=") + 10)).getPayload();
        assertThat(claims.getIssuer()).isEqualTo("push@demo.test");
        assertThat(claims.getAudience()).containsExactly(base + "/token");
        assertThat(claims.get("scope")).isEqualTo("https://www.googleapis.com/auth/firebase.messaging");

        assertThat(authorizations).containsOnly("Bearer at-1");
        assertThat(messages.get(0)).contains("\"token\":\"phone-token\"", "\"title\":\"Title\"",
                "\"body\":\"Body\"", "\"entityId\":\"9\"");
    }

    @Test
    @DisplayName("an uninstalled app is TOKEN_GONE; other refusals are failures to retry")
    void refusals() {
        status = 404;
        answer = "{\"error\":{\"details\":[{\"errorCode\":\"UNREGISTERED\"}]}}";
        assertThat(send()).isEqualTo(PushSender.Result.TOKEN_GONE);

        status = 503;
        answer = "{}";
        assertThatThrownBy(this::send).isInstanceOf(PushDeliveryException.class).hasMessageContaining("503");

        status = 401;
        assertThatThrownBy(this::send).isInstanceOf(PushDeliveryException.class);
        status = 200;
        assertThat(send()).isEqualTo(PushSender.Result.DELIVERED);
        assertThat(authorizations).last().isEqualTo("Bearer at-2"); // the refused access token was dropped
    }
}
