package com.wheelshiftpro.mapper;

import com.wheelshiftpro.dto.request.TaskRequest;
import com.wheelshiftpro.dto.response.TaskResponse;
import com.wheelshiftpro.entity.Task;
import com.wheelshiftpro.utils.FileUrlBuilder;
import org.mapstruct.*;

import java.util.List;

/**
 * MapStruct mapper for Task entity and DTOs.
 */
@Mapper(uses = FileIdMappings.class, componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.IGNORE, imports = { FileUrlBuilder.class })
public interface TaskMapper {

    /**
     * Converts Task entity to TaskResponse DTO.
     */
    @Mapping(source = "assignee.id", target = "assigneeId")
    @Mapping(source = "assignee.name", target = "assigneeName")
    @Mapping(source = "createdBy.id", target = "createdById")
    @Mapping(source = "createdBy.name", target = "createdByName")
    @Mapping(target = "attachmentFileIds", expression = "java(FileUrlBuilder.splitToList(task.getAttachmentFileIds()))")
    @Mapping(target = "attachmentFileUrls", expression = "java(FileUrlBuilder.buildFileUrls(task.getAttachmentFileIds()))")
    TaskResponse toResponse(Task task);

    /**
     * Converts TaskRequest DTO to Task entity.
     * Note: assignee must be set manually in service layer
     */
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "assignee", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "attachmentFileIds", expression = "java(FileUrlBuilder.joinList(request.getAttachmentFileIds()))")
    Task toEntity(TaskRequest request);

    /**
     * Converts list of Task entities to list of TaskResponse DTOs.
     */
    List<TaskResponse> toResponseList(List<Task> tasks);

    /**
     * Updates Task entity from TaskRequest DTO.
     * Ignores null values in the request.
     * Note: assignee and status are handled by the service layer (status changes follow BL 13.2).
     */
    @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "assignee", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "status", ignore = true)
    @Mapping(target = "attachmentFileIds", source = "attachmentFileIds", qualifiedByName = "joinFileIds")
    void updateEntityFromRequest(TaskRequest request, @MappingTarget Task task);
}
