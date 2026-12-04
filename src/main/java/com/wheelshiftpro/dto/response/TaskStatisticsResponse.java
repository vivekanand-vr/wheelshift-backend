package com.wheelshiftpro.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * Task statistics ({@code GET /api/v1/tasks/statistics}).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TaskStatisticsResponse {
    private long totalTasks;
    /** Tasks past their due date that are not DONE. */
    private long overdueTasks;
    /** Count per TaskStatus name. */
    private Map<String, Long> statusCounts;
    /** Count per TaskPriority name. */
    private Map<String, Long> priorityCounts;
}
