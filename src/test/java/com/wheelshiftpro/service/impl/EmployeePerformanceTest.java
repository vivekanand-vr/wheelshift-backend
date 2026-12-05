package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.dto.response.EmployeePerformanceResponse;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.SaleRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Employee performance must be scoped to the employee (it previously returned company-wide totals).
 */
@ExtendWith(MockitoExtension.class)
class EmployeePerformanceTest {

    @Mock EmployeeRepository employeeRepository;
    @Mock SaleRepository saleRepository;

    @Mock
    private com.wheelshiftpro.service.rbac.DataScopeFilter dataScopeFilter;

    @InjectMocks EmployeeServiceImpl employeeService;

    private Employee employee() {
        Employee e = Employee.builder().name("Priya Nair").position("Sales Executive").build();
        e.setId(12L);
        return e;
    }

    @Test
    @DisplayName("aggregates only the employee's sales within the inclusive date range")
    void scopedToEmployeeAndRange() {
        when(employeeRepository.findById(12L)).thenReturn(Optional.of(employee()));
        when(saleRepository.summarizeSalesForEmployee(eq(12L), any(), any()))
                .thenReturn(List.<Object[]>of(new Object[]{3L, new BigDecimal("90000.00"), new BigDecimal("2700.00")}));

        EmployeePerformanceResponse response = employeeService.getEmployeePerformance(
                12L, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31));

        verify(saleRepository).summarizeSalesForEmployee(12L,
                LocalDateTime.of(2026, 1, 1, 0, 0), LocalDateTime.of(2026, 2, 1, 0, 0));
        assertThat(response.getEmployeeId()).isEqualTo(12L);
        assertThat(response.getTotalSales()).isEqualTo(3);
        assertThat(response.getTotalRevenue()).isEqualByComparingTo("90000.00");
        assertThat(response.getTotalCommission()).isEqualByComparingTo("2700.00");
        assertThat(response.getAverageSalePrice()).isEqualByComparingTo("30000.00");
    }

    @Test
    @DisplayName("no sales → zeros, no division by zero")
    void noSales() {
        when(employeeRepository.findById(12L)).thenReturn(Optional.of(employee()));
        when(saleRepository.summarizeSalesForEmployee(eq(12L), any(), any()))
                .thenReturn(List.<Object[]>of(new Object[]{0L, BigDecimal.ZERO, BigDecimal.ZERO}));

        EmployeePerformanceResponse response = employeeService.getEmployeePerformance(12L);

        assertThat(response.getTotalSales()).isZero();
        assertThat(response.getAverageSalePrice()).isEqualByComparingTo("0");
        assertThat(response.getStartDate()).isNull();
    }

    @Test
    @DisplayName("end before start → IllegalArgumentException (400)")
    void invalidRange() {
        assertThatThrownBy(() -> employeeService.getEmployeePerformance(
                12L, LocalDate.of(2026, 2, 1), LocalDate.of(2026, 1, 1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("unknown employee → ResourceNotFoundException")
    void unknownEmployee() {
        when(employeeRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> employeeService.getEmployeePerformance(99L))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}
