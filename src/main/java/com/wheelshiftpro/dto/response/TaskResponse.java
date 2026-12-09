package com.wheelshiftpro.dto.response;

import com.wheelshiftpro.enums.TaskPriority;
import com.wheelshiftpro.enums.TaskStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

/**
 * DTO for task response.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TaskResponse {

    private Long id;
    private String title;
    private String description;
    private TaskStatus status;
    private Long assigneeId;
    private String assigneeName;
    private Long createdById;
    private String createdByName;
    private LocalDateTime dueDate;
    private TaskPriority priority;
    private List<String> tags;
    private List<String> attachmentFileIds;
    private List<String> attachmentFileUrls;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    /**
     * Actions the current employee may perform on this record (detail endpoint only; omitted in
     * lists). See {@code AllowedActionsService} for the vocabulary, e.g. {@code CHANGE_STATUS:MAINTENANCE}.
     */
    private List<String> allowedActions;
}
