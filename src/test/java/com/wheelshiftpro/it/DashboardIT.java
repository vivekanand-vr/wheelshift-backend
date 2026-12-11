package com.wheelshiftpro.it;

import com.wheelshiftpro.dto.request.SaleRequest;
import com.wheelshiftpro.dto.response.dashboard.AdminDashboardResponse;
import com.wheelshiftpro.entity.Car;
import com.wheelshiftpro.entity.Client;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.service.DashboardService;
import com.wheelshiftpro.service.SaleService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The dashboard aggregates (issue 032) on MySQL: the SQL functions and CASE expressions they use run there, and a
 * new sale moves the figures by exactly its amount. (Caching is off in the test profile.)
 */
@DisplayName("Dashboards on MySQL")
class DashboardIT extends IntegrationTestBase {

    @Autowired
    DashboardService dashboardService;

    @Autowired
    SaleService saleService;

    @Test
    @DisplayName("every role dashboard is built, and a sale adds its amount to revenue and this month's count")
    void dashboards() {
        record Fixture(Car car, Client client, Employee seller) {}
        Fixture f = committed(() -> new Fixture(car(location(10, 1, 0), CarStatus.AVAILABLE, "8000"), client(), employee()));
        Long me = f.seller().getId();
        int month = LocalDate.now().getMonthValue();

        AdminDashboardResponse before = dashboardService.getAdminDashboard(me);

        SaleRequest request = new SaleRequest();
        request.setCarId(f.car().getId());
        request.setClientId(f.client().getId());
        request.setEmployeeId(me);
        request.setSaleDate(LocalDateTime.now().minusMinutes(1));
        request.setSalePrice(new BigDecimal("12345.67"));
        saleService.createSale(request);

        AdminDashboardResponse after = dashboardService.getAdminDashboard(me);
        assertThat(after.getRevenue().getTotalRevenue().subtract(before.getRevenue().getTotalRevenue()))
                .isEqualByComparingTo("12345.67");
        assertThat(after.getOverview().getSoldCarsThisMonth() - before.getOverview().getSoldCarsThisMonth()).isEqualTo(1);
        assertThat(after.getRevenue().getRevenueTrend().get(month - 1).getSalesCount()
                - before.getRevenue().getRevenueTrend().get(month - 1).getSalesCount()).isEqualTo(1);
        assertThat(after.getTopEmployees()).extracting(AdminDashboardResponse.EmployeePerformance::getEmployeeId)
                .contains(me);

        assertThat(dashboardService.getSalesDashboard(me).getPersonalStats().getSalesThisMonth()).isEqualTo(1);
        assertThat(dashboardService.getFinanceDashboard(me).getProfitability()).isNotNull();
        assertThat(dashboardService.getInspectorDashboard(me).getVehicleStatus()).isNotNull();
        assertThat(dashboardService.getStoreManagerDashboard(me).getLocationOverview()).isNotNull();
    }
}
