package com.wheelshiftpro.mapper;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.dto.response.EventAttendeeResponse;
import com.wheelshiftpro.dto.request.EventRequest;
import com.wheelshiftpro.dto.response.EventResponse;
import com.wheelshiftpro.entity.Event;
import com.wheelshiftpro.utils.FileUrlBuilder;
import org.mapstruct.*;

import java.util.List;

/**
 * MapStruct mapper for Event entity and DTOs.
 */
@Mapper(uses = FileIdMappings.class, componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.IGNORE, imports = { FileUrlBuilder.class })
public interface EventMapper {

    /**
     * Converts Event entity to EventResponse DTO.
     */
    @Mapping(source = "car.id", target = "carId")
    @Mapping(source = "car.vinNumber", target = "carVin")
    @Mapping(source = "motorcycle.id", target = "motorcycleId")
    @Mapping(source = "motorcycle.vinNumber", target = "motorcycleVin")
    @Mapping(target = "attachmentFileIds", expression = "java(FileUrlBuilder.splitToList(event.getAttachmentFileIds()))")
    @Mapping(target = "attachmentFileUrls", expression = "java(FileUrlBuilder.buildFileUrls(event.getAttachmentFileIds()))")
    @Mapping(source = "client.id", target = "clientId")
    @Mapping(source = "client.name", target = "clientName")
    @Mapping(target = "attendees", expression = "java(toAttendees(event.getAttendees()))")
    @Mapping(target = "vehicle", expression = "java(VehicleSummaries.of(event.getCar(), event.getMotorcycle()))")
    EventResponse toResponse(Event event);

    /** Attendees sorted by name for stable output. */
    default List<EventAttendeeResponse> toAttendees(java.util.Set<Employee> attendees) {
        if (attendees == null) {
            return List.of();
        }
        return attendees.stream()
                .sorted(java.util.Comparator.comparing(Employee::getName,
                        java.util.Comparator.nullsLast(String::compareToIgnoreCase)))
                .map(e -> new EventAttendeeResponse(e.getId(), e.getName()))
                .toList();
    }

    /**
     * Converts EventRequest DTO to Event entity.
     */
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "car", ignore = true) // set in the service
    @Mapping(target = "motorcycle", ignore = true)
    @Mapping(target = "attachmentFileIds", expression = "java(FileUrlBuilder.joinList(request.getAttachmentFileIds()))")
    @Mapping(target = "client", ignore = true)
    @Mapping(target = "attendees", ignore = true)
    Event toEntity(EventRequest request);

    /**
     * Converts list of Event entities to list of EventResponse DTOs.
     */
    List<EventResponse> toResponseList(List<Event> events);

    /**
     * Updates Event entity from EventRequest DTO.
     * Ignores null values in the request.
     */
    @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "car", ignore = true) // set in the service
    @Mapping(target = "motorcycle", ignore = true)
    @Mapping(target = "attachmentFileIds", source = "attachmentFileIds", qualifiedByName = "joinFileIds")
    @Mapping(target = "client", ignore = true)
    @Mapping(target = "attendees", ignore = true)
    void updateEntityFromRequest(EventRequest request, @MappingTarget Event event);
}
