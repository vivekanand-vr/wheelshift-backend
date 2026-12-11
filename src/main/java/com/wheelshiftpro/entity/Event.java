package com.wheelshiftpro.entity;

import java.util.Set;
import java.util.HashSet;
import com.wheelshiftpro.enums.VehicleType;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

import java.time.LocalDateTime;

/**
 * Entity representing a calendar event.
 * Tracks important business dates including inspections, reservations, and
 * custom events.
 */
@Entity
@Table(name = "events")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Event extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank(message = "Type is required")
    @Size(max = 64, message = "Type must not exceed 64 characters")
    @Column(name = "type", length = 64, nullable = false)
    private String type;

    @Size(max = 128, message = "Name must not exceed 128 characters")
    @Column(name = "name", length = 128)
    private String name;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "car_id", foreignKey = @ForeignKey(name = "fk_event_car"))
    private Car car;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "motorcycle_id", foreignKey = @ForeignKey(name = "fk_event_motorcycle"))
    private Motorcycle motorcycle;

    @Enumerated(EnumType.STRING)
    @Column(name = "vehicle_type", length = 20)
    private VehicleType vehicleType;

    @Size(max = 128, message = "Title must not exceed 128 characters")
    @Column(name = "title", length = 128)
    private String title;

    @NotNull(message = "Start time is required")
    @Column(name = "start_time", nullable = false)
    private LocalDateTime startTime;

    @Column(name = "end_time")
    private LocalDateTime endTime;

    /** When the 24 h reminder went out (NULL = not yet); reset when the event is rescheduled. */
    @Column(name = "reminder_24h_sent_at")
    private LocalDateTime reminder24hSentAt;

    /** When the 1 h reminder went out (NULL = not yet); reset when the event is rescheduled. */
    @Column(name = "reminder_1h_sent_at")
    private LocalDateTime reminder1hSentAt;

    @Column(name = "attachment_file_ids", columnDefinition = "TEXT")
    private String attachmentFileIds;

    /** Client the appointment is with (optional). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "client_id", foreignKey = @ForeignKey(name = "fk_event_client"))
    private Client client;

    @Size(max = 255, message = "Location must not exceed 255 characters")
    @Column(name = "location", length = 255)
    private String location;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    /** Employees attending the event. */
    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(name = "event_attendees",
            joinColumns = @JoinColumn(name = "event_id"),
            inverseJoinColumns = @JoinColumn(name = "employee_id"))
    @Builder.Default
    private Set<Employee> attendees = new HashSet<>();
}
