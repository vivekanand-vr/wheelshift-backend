package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.enums.VehicleType;
import java.util.stream.Collectors;
import java.util.Set;
import java.util.LinkedHashSet;
import com.wheelshiftpro.entity.Client;
import com.wheelshiftpro.dto.request.EventRequest;
import com.wheelshiftpro.dto.response.EventResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.Event;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.exception.BusinessException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.mapper.EventMapper;
import com.wheelshiftpro.repository.CarRepository;
import com.wheelshiftpro.repository.ClientRepository;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.EventRepository;
import com.wheelshiftpro.repository.MotorcycleRepository;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.service.AuditService;
import com.wheelshiftpro.service.EventService;
import com.wheelshiftpro.service.rbac.DataScopeFilter;
import com.wheelshiftpro.service.rbac.ScopeContext;
import com.wheelshiftpro.utils.ScopeSpecifications;
import org.springframework.data.jpa.domain.Specification;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import com.wheelshiftpro.utils.PageRequests;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(rollbackFor = Exception.class)
public class EventServiceImpl implements EventService {

    private final EventRepository eventRepository;
    private final CarRepository carRepository;
    private final MotorcycleRepository motorcycleRepository;
    private final EmployeeRepository employeeRepository;
    private final ClientRepository clientRepository;
    private final EventMapper eventMapper;
    private final AuditService auditService;
    private final DataScopeFilter dataScopeFilter;

    @Override
    public EventResponse createEvent(EventRequest request) {
        log.debug("Creating event: {}", request.getTitle());

        // Validate endTime > startTime
        if (request.getEndTime() != null && request.getStartTime() != null &&
                !request.getEndTime().isAfter(request.getStartTime())) {
            throw new BusinessException("End time must be after start time", "INVALID_END_TIME");
        }

        // No event changes a vehicle's status: only reservations reserve a vehicle, also for a test drive
        Event event = eventMapper.toEntity(request);
        applyVehicle(event, request);
        applyClientAndAttendees(event, request);

        Event saved = eventRepository.save(event);

        auditService.log(AuditCategory.SYSTEM, saved.getId(), "CREATE", AuditLevel.REGULAR,
                resolveCurrentEmployee(), "Event: " + saved.getTitle());

        log.info("Created event with ID: {}", saved.getId());
        return eventMapper.toResponse(saved);
    }

    @Override
    public EventResponse updateEvent(Long id, EventRequest request) {
        log.debug("Updating event ID: {}", id);

        Event event = eventRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Event", "id", id));
        assertInScope(event);

        // Validate endTime > startTime
        if (request.getEndTime() != null && request.getStartTime() != null &&
                !request.getEndTime().isAfter(request.getStartTime())) {
            throw new BusinessException("End time must be after start time", "INVALID_END_TIME");
        }

        LocalDateTime previousStart = event.getStartTime();
        eventMapper.updateEntityFromRequest(request, event);
        applyVehicle(event, request);
        applyClientAndAttendees(event, request);
        if (!java.util.Objects.equals(previousStart, event.getStartTime())) {
            // Rescheduled: the reminders are due again for the new start time
            event.setReminder24hSentAt(null);
            event.setReminder1hSentAt(null);
        }
        Event updated = eventRepository.save(event);

        auditService.log(AuditCategory.SYSTEM, id, "UPDATE", AuditLevel.REGULAR,
                resolveCurrentEmployee(), "Event updated");

        log.info("Updated event ID: {}", id);
        return eventMapper.toResponse(updated);
    }

    @Override
    @Transactional(readOnly = true)
    public EventResponse getEventById(Long id) {
        log.debug("Fetching event ID: {}", id);

        Event event = eventRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Event", "id", id));
        assertInScope(event);

        return eventMapper.toResponse(event);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<EventResponse> getAllEvents(int page, int size) {
        log.debug("Fetching all events - page: {}, size: {}", page, size);

        Pageable pageable = PageRequests.of(page, size, Sort.by("startTime").descending());
        Page<Event> eventsPage = page(ScopeSpecifications.all(), pageable, () -> eventRepository.findAll(pageable));

        return buildPageResponse(eventsPage);
    }

    @Override
    public void deleteEvent(Long id) {
        log.debug("Deleting event ID: {}", id);

        Event event = eventRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Event", "id", id));
        assertInScope(event);

        auditService.log(AuditCategory.SYSTEM, id, "DELETE", AuditLevel.HIGH,
                resolveCurrentEmployee(), "Event deleted: " + event.getTitle());

        eventRepository.delete(event);
        log.info("Deleted event ID: {}", id);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<EventResponse> getEventsByEmployee(Long employeeId, int page, int size) {
        log.debug("Fetching events for employee ID: {}", employeeId);

        if (!employeeRepository.existsById(employeeId)) {
            throw new ResourceNotFoundException("Employee", "id", employeeId);
        }

        Pageable pageable = PageRequests.of(page, size, Sort.by("startTime"));
        Page<Event> eventsPage = page(attendedBy(employeeId), pageable, () -> eventRepository.findByAttendeeId(employeeId, pageable));

        return buildPageResponse(eventsPage);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<EventResponse> getEventsByClient(Long clientId, int page, int size) {
        log.debug("Fetching events for client ID: {}", clientId);

        if (!clientRepository.existsById(clientId)) {
            throw new ResourceNotFoundException("Client", "id", clientId);
        }

        Pageable pageable = PageRequests.of(page, size, Sort.by("startTime"));
        Page<Event> eventsPage = page((r, q, cb) -> cb.equal(r.get("client").get("id"), clientId), pageable,
                () -> eventRepository.findByClientId(clientId, pageable));

        return buildPageResponse(eventsPage);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<EventResponse> getEventsByDateRange(LocalDateTime startDate, LocalDateTime endDate,
                                                             int page, int size) {
        log.debug("Fetching events between {} and {}", startDate, endDate);

        Pageable pageable = PageRequests.of(page, size, Sort.by("startTime"));
        Specification<Event> criteria = (r, q, cb) -> cb.between(r.get("startTime"), startDate, endDate);
        return buildPageResponse(pageInDb(criteria, pageable));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<EventResponse> getUpcomingEvents(int page, int size) {
        log.debug("Fetching upcoming events");

        LocalDateTime now = LocalDateTime.now();
        Pageable pageable = PageRequests.of(page, size, Sort.by("startTime"));
        Specification<Event> criteria = (r, q, cb) -> cb.greaterThanOrEqualTo(r.get("startTime"), now);
        return buildPageResponse(pageInDb(criteria, pageable));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<EventResponse> getTodayEvents(int page, int size) {
        log.debug("Fetching today's events");

        LocalDateTime startOfDay = LocalDateTime.now().toLocalDate().atStartOfDay();
        LocalDateTime endOfDay = startOfDay.plusDays(1);

        Pageable pageable = PageRequests.of(page, size, Sort.by("startTime"));
        Specification<Event> criteria = (r, q, cb) -> cb.and(
                cb.greaterThanOrEqualTo(r.get("startTime"), startOfDay),
                cb.lessThan(r.get("startTime"), endOfDay));
        return buildPageResponse(pageInDb(criteria, pageable));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<EventResponse> searchEventsByTitle(String title, int page, int size) {
        log.debug("Searching events by title: {}", title);

        Pageable pageable = PageRequests.of(page, size, Sort.by("startTime").descending());
        Page<Event> eventsPage = page((r, q, cb) -> cb.like(cb.lower(r.get("title")), "%" + title.toLowerCase() + "%"), pageable,
                () -> eventRepository.findByTitleContainingIgnoreCase(title, pageable));

        return buildPageResponse(eventsPage);
    }

    private PageResponse<EventResponse> buildPageResponse(Page<Event> page) {
        List<EventResponse> content = eventMapper.toResponseList(page.getContent());

        return PageResponse.<EventResponse>builder()
                .content(content)
                .pageNumber(page.getNumber())
                .pageSize(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .last(page.isLast())
                .first(page.isFirst())
                .build();
    }

    /**
     * Links the car or the motorcycle from the request (never both). Without one, a new event has no vehicle and
     * an existing event keeps its own.
     */
    private void applyVehicle(Event event, EventRequest request) {
        if (request.getCarId() != null && request.getMotorcycleId() != null) {
            throw new BusinessException("Event can only reference one vehicle (car or motorcycle)", "MULTIPLE_VEHICLES");
        }
        if (request.getCarId() != null) {
            event.setCar(carRepository.findById(request.getCarId())
                    .orElseThrow(() -> new ResourceNotFoundException("Car", "id", request.getCarId())));
            event.setMotorcycle(null);
            event.setVehicleType(VehicleType.CAR);
        } else if (request.getMotorcycleId() != null) {
            event.setMotorcycle(motorcycleRepository.findById(request.getMotorcycleId())
                    .orElseThrow(() -> new ResourceNotFoundException("Motorcycle", "id", request.getMotorcycleId())));
            event.setCar(null);
            event.setVehicleType(VehicleType.MOTORCYCLE);
        }
    }

    /**
     * Wires the client and attendees from the request. On update, null fields leave the current
     * values unchanged; an empty attendee list clears the attendees.
     */
    private void applyClientAndAttendees(Event event, EventRequest request) {
        if (request.getClientId() != null) {
            Client client = clientRepository.findById(request.getClientId())
                    .orElseThrow(() -> new ResourceNotFoundException("Client", "id", request.getClientId()));
            event.setClient(client);
        }
        if (request.getAttendeeIds() != null) {
            Set<Long> ids = new LinkedHashSet<>(request.getAttendeeIds());
            ids.remove(null);
            List<Employee> attendees = employeeRepository.findAllById(ids);
            if (attendees.size() != ids.size()) {
                Set<Long> found = attendees.stream().map(Employee::getId).collect(Collectors.toSet());
                List<Long> missing = ids.stream().filter(id -> !found.contains(id)).toList();
                throw new ResourceNotFoundException("Employee(s) not found: " + missing);
            }
            event.getAttendees().clear();
            event.getAttendees().addAll(attendees);
        }
    }

    private Employee resolveCurrentEmployee() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof EmployeeUserDetails u) {
            return employeeRepository.getReferenceById(u.getId());
        }
        return null;
    }
    // ---- data scope ----

    /**
     * Events follow the linked vehicle's location (events without a vehicle are not location-bound), and
     * under ASSIGNMENT / DEPARTMENT scope the employee sees events with an attendee in scope (their own
     * events, or their department's).
     */
    static Specification<Event> scopeSpec(ScopeContext scope) {
        return ScopeSpecifications.<Event>vehicleLocation(scope, "car", "motorcycle")
                .and(ScopeSpecifications.attendee(scope));
    }

    static boolean visible(ScopeContext scope, Event event) {
        return scope.allowsVehicle(event.getCar(), event.getMotorcycle())
                && (!scope.restrictsOwner() || event.getAttendees().stream().anyMatch(scope::allowsOwner));
    }

    private void assertInScope(Event event) {
        dataScopeFilter.check(scope -> visible(scope, event), null, null);
    }

    /** The database pages and counts (with the data scope when one applies), so totals are right for any page. */
    private Page<Event> pageInDb(Specification<Event> criteria, Pageable pageable) {
        return page(criteria, pageable, () -> eventRepository.findAll(criteria, pageable));
    }

    private Page<Event> page(Specification<Event> criteria, Pageable pageable, Supplier<Page<Event>> unrestricted) {
        return dataScopeFilter.restriction()
                .map(scope -> eventRepository.findAll(criteria.and(scopeSpec(scope)), pageable))
                .orElseGet(unrestricted);
    }

    private static Specification<Event> attendedBy(Long employeeId) {
        return (r, q, cb) -> {
            var sub = q.subquery(Long.class);
            var event = sub.correlate(r);
            var attendee = event.join("attendees");
            sub.select(attendee.<Long>get("id")).where(cb.equal(attendee.get("id"), employeeId));
            return cb.exists(sub);
        };
    }
}
