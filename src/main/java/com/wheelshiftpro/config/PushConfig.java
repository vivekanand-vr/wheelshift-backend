package com.wheelshiftpro.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wheelshiftpro.service.push.FcmPushSender;
import com.wheelshiftpro.service.push.PushSender;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

/**
 * Push delivery. With {@code notification.push.fcm.credentials-file} (FCM_CREDENTIALS_FILE) set to a Firebase
 * service-account JSON file, notifications go out through Firebase; startup fails if the file cannot be read.
 * Without it (local dev, tests) they are only logged, like emails without a mail server.
 */
@Configuration
@Slf4j
public class PushConfig {

    @Bean
    public PushSender pushSender(@Value("${notification.push.fcm.credentials-file:}") String credentialsFile,
                                 @Value("${notification.push.fcm.base-url:https://fcm.googleapis.com}") String baseUrl) {
        if (!StringUtils.hasText(credentialsFile)) {
            log.warn("notification.push.fcm.credentials-file is not set: push notifications are logged, not sent "
                    + "(set FCM_CREDENTIALS_FILE to send them)");
            return (token, title, body, data) -> {
                log.info("[push:log-only] title={} data={}", title, data);
                return PushSender.Result.DELIVERED;
            };
        }
        SimpleClientHttpRequestFactory requests = new SimpleClientHttpRequestFactory();
        requests.setConnectTimeout(Duration.ofSeconds(5));
        requests.setReadTimeout(Duration.ofSeconds(10));
        return new FcmPushSender(RestClient.builder().requestFactory(requests).build(),
                readServiceAccount(Path.of(credentialsFile)), baseUrl);
    }

    static FcmPushSender.ServiceAccount readServiceAccount(Path file) {
        try {
            JsonNode json = new ObjectMapper().readTree(Files.readString(file));
            return new FcmPushSender.ServiceAccount(required(json, "project_id"), required(json, "client_email"),
                    required(json, "private_key"), required(json, "token_uri"));
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read the Firebase service account file " + file, e);
        }
    }

    private static String required(JsonNode json, String field) {
        String value = json.path(field).asText("");
        if (value.isBlank()) {
            throw new IllegalStateException("The Firebase service account file has no " + field);
        }
        return value;
    }
}
