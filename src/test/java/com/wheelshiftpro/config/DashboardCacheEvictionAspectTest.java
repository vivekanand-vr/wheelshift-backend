package com.wheelshiftpro.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.wheelshiftpro.messaging.NotificationJobMessage;
import com.wheelshiftpro.service.CacheInvalidationService;
import com.wheelshiftpro.service.impl.FakeAspectTargetServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@DisplayName("Dashboard cache eviction & SSE payload")
class DashboardCacheEvictionAspectTest {

    @Mock CacheInvalidationService cacheInvalidationService;

    FakeAspectTargetServiceImpl service;

    @BeforeEach
    void proxy() {
        AspectJProxyFactory factory = new AspectJProxyFactory(new FakeAspectTargetServiceImpl());
        factory.setProxyTargetClass(true);
        factory.addAspect(new DashboardCacheEvictionAspect(cacheInvalidationService));
        service = factory.getProxy();
    }

    @Test
    @DisplayName("write-style methods (create/update/delete/move/assign/cancel/convert/expire/mark) clear the dashboards")
    void writesEvict() {
        service.createThing();
        service.updateThing();
        service.deleteThing();
        service.moveThing();
        service.assignThing();
        service.cancelThing();
        service.convertThing();
        service.expireThings();
        service.markDone();

        verify(cacheInvalidationService, times(9)).invalidateDashboards();
    }

    @Test
    @DisplayName("reads do not clear anything")
    void readsDoNot() {
        service.getThing();
        service.searchThings();

        verify(cacheInvalidationService, never()).invalidateDashboards();
    }

    @Test
    @DisplayName("a failed write does not clear the cache")
    void failedWriteDoesNotEvict() {
        assertThatThrownBy(service::createThingFailing).isInstanceOf(IllegalStateException.class);

        verify(cacheInvalidationService, never()).invalidateDashboards();
    }

    @Test
    @DisplayName("a cache failure never fails the business operation")
    void cacheFailureSwallowed() {
        doThrow(new RuntimeException("redis down")).when(cacheInvalidationService).invalidateDashboards();

        assertThat(service.createThing()).isEqualTo("created");
    }

    @Test
    @DisplayName("SSE payload exposes id (= jobId) and Kafka deserialization still accepts it")
    void notificationMessageIdAlias() throws Exception {
        ObjectMapper mapper = new JacksonConfig().objectMapper();
        NotificationJobMessage message = NotificationJobMessage.builder().jobId(42L).title("Task overdue").build();

        String json = mapper.writeValueAsString(message);

        assertThat(json).contains("\"id\":42").contains("\"jobId\":42");
        NotificationJobMessage back = mapper.readValue(json, NotificationJobMessage.class);
        assertThat(back.getJobId()).isEqualTo(42L);
        assertThat(back.getTitle()).isEqualTo("Task overdue");
    }
}
