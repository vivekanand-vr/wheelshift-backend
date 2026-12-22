package com.wheelshiftpro.service.push;

import io.jsonwebtoken.Jwts;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Map;

/**
 * Firebase Cloud Messaging, HTTP v1 API (Android, and iOS through APNs). Authenticates as the Firebase service
 * account: a signed JWT is exchanged for an OAuth access token, which is reused until shortly before it expires.
 */
@Slf4j
public class FcmPushSender implements PushSender {

    private static final String SCOPE = "https://www.googleapis.com/auth/firebase.messaging";
    private static final String GRANT_TYPE = "urn:ietf:params:oauth:grant-type:jwt-bearer";

    /** The fields of the service-account JSON file that are needed here. */
    public record ServiceAccount(String projectId, String clientEmail, String privateKeyPem, String tokenUri) {
    }

    private final RestClient http;
    private final ServiceAccount account;
    private final String sendUrl;
    private final PrivateKey privateKey;

    private String accessToken;
    private Instant accessTokenExpiresAt = Instant.EPOCH;

    public FcmPushSender(RestClient http, ServiceAccount account, String fcmBaseUrl) {
        this.http = http;
        this.account = account;
        this.sendUrl = fcmBaseUrl + "/v1/projects/" + account.projectId() + "/messages:send";
        this.privateKey = parse(account.privateKeyPem());
    }

    @Override
    public Result send(String pushToken, String title, String body, Map<String, String> data) {
        Map<String, Object> message = Map.of("message", Map.of(
                "token", pushToken,
                "notification", Map.of("title", title, "body", body),
                "data", data,
                "android", Map.of("priority", "HIGH"),
                "apns", Map.of("payload", Map.of("aps", Map.of("sound", "default")))));
        try {
            String bearer = accessToken();
            http.post().uri(sendUrl)
                    .headers(headers -> headers.setBearerAuth(bearer))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(message)
                    .retrieve()
                    .toBodilessEntity();
            return Result.DELIVERED;
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().isSameCodeAs(HttpStatus.NOT_FOUND) || e.getResponseBodyAsString().contains("UNREGISTERED")) {
                return Result.TOKEN_GONE;
            }
            if (e.getStatusCode().isSameCodeAs(HttpStatus.UNAUTHORIZED)) {
                forgetAccessToken();
            }
            throw new PushDeliveryException("Firebase answered " + e.getStatusCode().value(), e);
        } catch (RestClientException e) {
            throw new PushDeliveryException("Firebase could not be reached: " + e.getMessage(), e);
        }
    }

    private synchronized String accessToken() {
        Instant now = Instant.now();
        if (now.isBefore(accessTokenExpiresAt)) {
            return accessToken;
        }
        String assertion = Jwts.builder()
                .issuer(account.clientEmail())
                .audience().single(account.tokenUri())
                .claim("scope", SCOPE)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(3600)))
                .signWith(privateKey, Jwts.SIG.RS256)
                .compact();
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", GRANT_TYPE);
        form.add("assertion", assertion);
        Map<?, ?> answer = http.post().uri(account.tokenUri())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(Map.class);
        if (answer == null || !(answer.get("access_token") instanceof String token)) {
            throw new RestClientException("no access token in the answer of " + account.tokenUri());
        }
        long seconds = answer.get("expires_in") instanceof Number n ? n.longValue() : 3600;
        accessToken = token;
        accessTokenExpiresAt = now.plusSeconds(Math.max(seconds - 60, 0));
        return token;
    }

    private synchronized void forgetAccessToken() {
        accessTokenExpiresAt = Instant.EPOCH;
    }

    private static PrivateKey parse(String pem) {
        String base64 = pem.replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
        try {
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64)));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("The private_key of the Firebase service account cannot be read", e);
        }
    }
}
