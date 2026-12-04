package com.wheelshiftpro.dto.response.dashboard;

import com.wheelshiftpro.enums.rbac.RoleType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Role-discriminated dashboard for the current user ({@code GET /api/v1/dashboard/me}).
 *
 * <p>{@code dashboardType} tells the client how to read {@code data}:
 * <ul>
 *   <li>{@code ADMIN} → {@link AdminDashboardResponse} (SUPER_ADMIN and ADMIN)</li>
 *   <li>{@code SALES} → {@link SalesDashboardResponse}</li>
 *   <li>{@code INSPECTOR} → {@link InspectorDashboardResponse}</li>
 *   <li>{@code FINANCE} → {@link FinanceDashboardResponse}</li>
 *   <li>{@code STORE_MANAGER} → {@link StoreManagerDashboardResponse}</li>
 * </ul>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CurrentUserDashboardResponse {

    public enum DashboardType { ADMIN, SALES, INSPECTOR, FINANCE, STORE_MANAGER }

    /** Which dashboard {@code data} contains. */
    private DashboardType dashboardType;

    /** The role the dashboard was chosen for (highest-privilege role of the employee). */
    private RoleType role;

    @Schema(oneOf = {
            AdminDashboardResponse.class,
            SalesDashboardResponse.class,
            InspectorDashboardResponse.class,
            FinanceDashboardResponse.class,
            StoreManagerDashboardResponse.class
    })
    private Object data;
}
