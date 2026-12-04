package com.wheelshiftpro.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * G16: LocalDateTime is a UTC instant on the wire — written with Z, read with or without offset.
 */
class UtcDateTimeJsonTest {

    record Payload(LocalDateTime at) {
    }

    private static JsonMapper apiMapper() {
        SimpleModule module = new SimpleModule();
        module.addSerializer(LocalDateTime.class, new UtcDateTimeJacksonConfig.UtcLocalDateTimeSerializer());
        module.addDeserializer(LocalDateTime.class, new UtcDateTimeJacksonConfig.UtcLocalDateTimeDeserializer());
        return JsonMapper.builder().addModule(module).build();
    }

    @Test
    @DisplayName("API (Jackson 3): serializes with an explicit Z")
    void apiSerializesWithZ() {
        String json = apiMapper().writeValueAsString(new Payload(LocalDateTime.of(2026, 12, 4, 10, 15, 30)));

        assertThat(json).isEqualTo("{\"at\":\"2026-12-04T10:15:30Z\"}");
    }

    @Test
    @DisplayName("API (Jackson 3): keeps fractional seconds")
    void apiKeepsFraction() {
        String json = apiMapper().writeValueAsString(new Payload(LocalDateTime.of(2026, 12, 4, 10, 15, 30, 123_000_000)));

        assertThat(json).contains("2026-12-04T10:15:30.123Z");
    }

    @Test
    @DisplayName("API (Jackson 3): offsets are converted to UTC; no offset is treated as UTC")
    void apiDeserializes() {
        JsonMapper mapper = apiMapper();
        LocalDateTime expected = LocalDateTime.of(2026, 12, 4, 10, 15, 30);

        assertThat(mapper.readValue("{\"at\":\"2026-12-04T10:15:30Z\"}", Payload.class).at()).isEqualTo(expected);
        assertThat(mapper.readValue("{\"at\":\"2026-12-04T15:45:30+05:30\"}", Payload.class).at()).isEqualTo(expected);
        assertThat(mapper.readValue("{\"at\":\"2026-12-04T10:15:30\"}", Payload.class).at()).isEqualTo(expected);
    }

    @Test
    @DisplayName("API (Jackson 3): invalid date is rejected")
    void apiRejectsGarbage() {
        assertThatThrownBy(() -> apiMapper().readValue("{\"at\":\"next tuesday\"}", Payload.class))
                .isInstanceOf(tools.jackson.core.JacksonException.class);
    }

    @Test
    @DisplayName("SSE / security handlers (Jackson 2 ObjectMapper): same format")
    void jackson2SameContract() throws Exception {
        ObjectMapper mapper = new JacksonConfig().objectMapper();

        String json = mapper.writeValueAsString(Map.of("at", LocalDateTime.of(2026, 12, 4, 10, 15, 30)));
        assertThat(json).isEqualTo("{\"at\":\"2026-12-04T10:15:30Z\"}");

        Payload read = mapper.readValue("{\"at\":\"2026-12-04T15:45:30+05:30\"}", Payload.class);
        assertThat(read.at()).isEqualTo(LocalDateTime.of(2026, 12, 4, 10, 15, 30));
    }
}
