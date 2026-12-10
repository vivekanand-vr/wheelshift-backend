package com.wheelshiftpro.config;

import com.wheelshiftpro.dto.request.CarModelRequest;
import com.wheelshiftpro.entity.CarModel;
import com.wheelshiftpro.mapper.CarModelMapper;
import com.wheelshiftpro.repository.CarModelRepository;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.CarModelService;
import com.wheelshiftpro.service.impl.CarModelServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Issue 031: catalogue reads are cached and a write evicts them (real Spring caching proxies). */
@DisplayName("Model catalogue caching")
class CatalogueCachingTest {

    static final CarModelRepository repository = mock(CarModelRepository.class);
    static final CarModelMapper mapper = mock(CarModelMapper.class);

    @Configuration
    @EnableCaching
    static class Config {
        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager("carModels");
        }

        @Bean
        CarModelService carModelService() {
            return new CarModelServiceImpl(repository, mapper, mock(AuditService.class), mock(EmployeeRepository.class));
        }
    }

    private AnnotationConfigApplicationContext context;
    private CarModelService service;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.reset(repository, mapper);
        context = new AnnotationConfigApplicationContext(Config.class);
        service = context.getBean(CarModelService.class);
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    @DisplayName("makes are read from the database once, then from the cache; a model write evicts them")
    void cachedAndEvicted() {
        when(repository.findDistinctMakes()).thenReturn(List.of("Honda", "Toyota"));

        assertThat(service.getAllMakes()).containsExactly("Honda", "Toyota");
        assertThat(service.getAllMakes()).containsExactly("Honda", "Toyota");
        verify(repository, times(1)).findDistinctMakes();

        CarModel saved = new CarModel();
        saved.setId(1L);
        when(repository.existsByMakeAndModelAndVariant(any(), any(), any())).thenReturn(false);
        when(mapper.toEntity(any())).thenReturn(saved);
        when(repository.save(any())).thenReturn(saved);
        service.createCarModel(new CarModelRequest());

        service.getAllMakes();
        verify(repository, times(2)).findDistinctMakes();
    }

    @Test
    @DisplayName("different arguments are cached under different keys")
    void keysPerArgument() {
        when(repository.findDistinctModelsByMake("Honda")).thenReturn(List.of("City"));
        when(repository.findDistinctModelsByMake("Toyota")).thenReturn(List.of("Corolla"));

        assertThat(service.getModelsByMake("Honda")).containsExactly("City");
        assertThat(service.getModelsByMake("Toyota")).containsExactly("Corolla");
        assertThat(service.getModelsByMake("Honda")).containsExactly("City");
        verify(repository, times(1)).findDistinctModelsByMake("Honda");
    }
}
