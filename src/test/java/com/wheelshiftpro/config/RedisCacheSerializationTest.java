package com.wheelshiftpro.config;

import com.wheelshiftpro.dto.response.CarModelResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.dto.response.rbac.PermissionResponse;
import com.wheelshiftpro.dto.response.rbac.RoleResponse;
import com.wheelshiftpro.enums.rbac.RoleType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Issue 031: every value type now cached survives the Redis JSON serializer (it embeds Java types, so e.g. an
 * immutable {@code List.of}/{@code toList()} result could be written but not read back).
 */
@DisplayName("Redis cache serialization of cached values")
class RedisCacheSerializationTest {

    private final GenericJackson2JsonRedisSerializer serializer = RedisConfig.createJsonSerializer();

    private Object roundTrip(Object value) {
        return serializer.deserialize(serializer.serialize(value));
    }

    @Test
    void modelPage() {
        CarModelResponse model = CarModelResponse.builder().id(1L).make("Toyota").model("Corolla").build();
        PageResponse<CarModelResponse> page = PageResponse.<CarModelResponse>builder()
                .content(new ArrayList<>(List.of(model))).pageNumber(0).pageSize(20).totalElements(1L).totalPages(1)
                .first(true).last(true).build();

        assertThat(roundTrip(page)).isEqualTo(page);
    }

    @Test
    void stringList() {
        ArrayList<String> makes = new ArrayList<>(List.of("Honda", "Toyota"));
        assertThat(roundTrip(makes)).isEqualTo(makes);
    }

    @Test
    void rolesWithPermissions() {
        PermissionResponse permission = PermissionResponse.builder().id(1L).name("cars:read").resource("cars")
                .action("read").createdAt(LocalDateTime.of(2026, 1, 1, 0, 0)).build();
        RoleResponse role = RoleResponse.builder().id(1L).name(RoleType.SALES).isSystem(true)
                .permissions(new LinkedHashSet<>(List.of(permission))).build();
        ArrayList<RoleResponse> roles = new ArrayList<>(List.of(role));

        assertThat(roundTrip(roles)).isEqualTo(roles);
        assertThat(roundTrip(new ArrayList<>(List.of(permission)))).isEqualTo(List.of(permission));
    }
}
