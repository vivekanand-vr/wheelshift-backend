package com.wheelshiftpro.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * Kanban board ({@code GET /api/v1/tasks/board}): one column per TaskStatus in workflow order.
 *
 * <p>Each column holds at most {@code columnLimit} tasks (DONE: the most recently updated
 * {@code doneLimit}); {@code totals} gives the full count per status so the UI can show "+N more".
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TaskBoardResponse {
    /** TaskStatus name → tasks (TODO, IN_PROGRESS, REVIEW, DONE). */
    private Map<String, List<TaskResponse>> columns;
    /** TaskStatus name → total matching tasks (may exceed the column size). */
    private Map<String, Long> totals;
    private int columnLimit;
    private int doneLimit;
}
