package com.wheelshiftpro.validation;

import com.wheelshiftpro.dto.request.CarRequest;
import com.wheelshiftpro.dto.request.MotorcycleRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Issue 014: {@code @Validated(OnCreate.class)} on POST /cars and POST /motorcycles must also run the Default
 * constraints (VIN length, year range, prices); {@code @Valid} on updates must not require the create-only fields.
 */
@DisplayName("Vehicle request validation groups")
class VehicleRequestValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    private static Set<String> invalidFields(Set<? extends ConstraintViolation<?>> violations) {
        return violations.stream().map(v -> v.getPropertyPath().toString()).collect(Collectors.toSet());
    }

    @Test
    @DisplayName("car create: an invalid VIN, year and price are rejected")
    void carCreate_defaultConstraintsRun() {
        CarRequest request = CarRequest.builder()
                .carModelId(1L).vinNumber("ABC").year(1500).sellingPrice(new BigDecimal("-5")).build();

        assertThat(invalidFields(validator.validate(request, OnCreate.class)))
                .contains("vinNumber", "year", "sellingPrice");
    }

    @Test
    @DisplayName("car create: a valid request passes; missing required fields are still reported")
    void carCreate_validAndRequired() {
        CarRequest valid = CarRequest.builder()
                .carModelId(1L).vinNumber("1HGCM82633A004352").year(2020).sellingPrice(new BigDecimal("15000")).build();
        assertThat(validator.validate(valid, OnCreate.class)).isEmpty();

        assertThat(invalidFields(validator.validate(new CarRequest(), OnCreate.class)))
                .contains("carModelId", "vinNumber", "year");
    }

    @Test
    @DisplayName("car update: the create-only required fields are not needed, the Default checks still run")
    void carUpdate_partial() {
        assertThat(validator.validate(CarRequest.builder().color("Red").build())).isEmpty();
        assertThat(invalidFields(validator.validate(CarRequest.builder().vinNumber("ABC").build())))
                .containsExactly("vinNumber");
    }

    @Test
    @DisplayName("motorcycle create: an invalid VIN, year and price are rejected")
    void motorcycleCreate_defaultConstraintsRun() {
        MotorcycleRequest request = MotorcycleRequest.builder()
                .motorcycleModelId(1L).vinNumber("ABC").manufactureYear(1500)
                .purchasePrice(new BigDecimal("-1")).purchaseDate(LocalDate.now()).build();

        assertThat(invalidFields(validator.validate(request, OnCreate.class)))
                .contains("vinNumber", "manufactureYear", "purchasePrice");
    }

    @Test
    @DisplayName("motorcycle create: a valid request passes; update needs no create-only fields")
    void motorcycle_validAndPartialUpdate() {
        MotorcycleRequest valid = MotorcycleRequest.builder()
                .motorcycleModelId(1L).vinNumber("JH2RC4467NM200123").manufactureYear(2022)
                .purchasePrice(new BigDecimal("5000")).purchaseDate(LocalDate.now()).build();
        assertThat(validator.validate(valid, OnCreate.class)).isEmpty();

        assertThat(validator.validate(MotorcycleRequest.builder().color("Black").build())).isEmpty();
    }
}
