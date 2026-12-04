package com.wheelshiftpro.config;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.deser.std.StdDeserializer;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.std.StdSerializer;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * API date-time contract (G16): every {@link LocalDateTime} is a UTC instant on the wire.
 *
 * <ul>
 *   <li><b>Serialization</b>: ISO-8601 with an explicit {@code Z}, e.g. {@code 2026-12-04T10:15:30Z}.</li>
 *   <li><b>Deserialization</b>: accepts an offset ({@code …Z}, {@code …+05:30}) and converts to UTC; a value
 *       without an offset is treated as UTC (backward compatible with existing clients).</li>
 * </ul>
 *
 * <p>This holds because the JVM default time zone is pinned to UTC at startup
 * ({@code WheelShiftProApplication}) and Hibernate reads/writes in UTC
 * ({@code hibernate.jdbc.time_zone=UTC}), so every {@code LocalDateTime} in the system is UTC.
 * {@code LocalDate} (calendar dates) and {@code LocalTime} (e.g. quiet hours) are unchanged.
 *
 * <p>Applies to the Jackson 3 {@code JsonMapper} used by Spring MVC.
 */
@Configuration
public class UtcDateTimeJacksonConfig {

    @Bean
    public JsonMapperBuilderCustomizer utcLocalDateTimeCustomizer() {
        SimpleModule module = new SimpleModule("UtcLocalDateTimeModule");
        module.addSerializer(LocalDateTime.class, new UtcLocalDateTimeSerializer());
        module.addDeserializer(LocalDateTime.class, new UtcLocalDateTimeDeserializer());
        return builder -> builder.addModule(module);
    }

    /** Writes a UTC {@link LocalDateTime} as {@code yyyy-MM-ddTHH:mm:ss[.fraction]Z}. */
    public static class UtcLocalDateTimeSerializer extends StdSerializer<LocalDateTime> {

        public UtcLocalDateTimeSerializer() {
            super(LocalDateTime.class);
        }

        @Override
        public void serialize(LocalDateTime value, JsonGenerator gen, SerializationContext ctxt) {
            gen.writeString(format(value));
        }

        public static String format(LocalDateTime value) {
            return value.atOffset(ZoneOffset.UTC).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        }
    }

    /** Reads ISO-8601 with or without offset; offsets are converted to UTC. */
    public static class UtcLocalDateTimeDeserializer extends StdDeserializer<LocalDateTime> {

        public UtcLocalDateTimeDeserializer() {
            super(LocalDateTime.class);
        }

        @Override
        public LocalDateTime deserialize(JsonParser p, DeserializationContext ctxt) {
            if (p.currentToken() != JsonToken.VALUE_STRING) {
                return (LocalDateTime) ctxt.handleUnexpectedToken(LocalDateTime.class, p);
            }
            String text = p.getString().trim();
            if (text.isEmpty()) {
                return null;
            }
            try {
                return parse(text);
            } catch (DateTimeParseException e) {
                return (LocalDateTime) ctxt.handleWeirdStringValue(LocalDateTime.class, text,
                        "expected ISO-8601 date-time, e.g. 2026-12-04T10:15:30Z");
            }
        }

        public static LocalDateTime parse(String text) {
            try {
                return OffsetDateTime.parse(text).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
            } catch (DateTimeParseException noOffset) {
                return LocalDateTime.parse(text); // no offset → already UTC
            }
        }
    }
}
