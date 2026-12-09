package com.wheelshiftpro.repository;

import com.wheelshiftpro.entity.Event;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Repository interface for Event entity.
 */
@Repository
public interface EventRepository extends JpaRepository<Event, Long>, JpaSpecificationExecutor<Event> {

    /**
     * Find events by type.
     */
    Page<Event> findByType(String type, Pageable pageable);

    /**
     * Find events by car.
     */
    Page<Event> findByCarId(Long carId, Pageable pageable);

    /**
     * Find events within date range.
     */
    @Query("SELECT e FROM Event e WHERE e.startTime BETWEEN :startTime AND :endTime ORDER BY e.startTime")
    List<Event> findEventsBetween(@Param("startTime") LocalDateTime startTime, 
                                   @Param("endTime") LocalDateTime endTime);

    /**
     * Find upcoming events.
     */
    @Query("SELECT e FROM Event e WHERE e.startTime >= :currentTime ORDER BY e.startTime")
    List<Event> findUpcomingEvents(@Param("currentTime") LocalDateTime currentTime, Pageable pageable);

    /**
     * Find events by type within date range.
     */
    @Query("SELECT e FROM Event e WHERE e.type = :type AND e.startTime BETWEEN :startTime AND :endTime ORDER BY e.startTime")
    List<Event> findByTypeAndDateRange(@Param("type") String type, 
                                       @Param("startTime") LocalDateTime startTime, 
                                       @Param("endTime") LocalDateTime endTime);

    /**
     * Find events by title containing (case insensitive).
     */
    Page<Event> findByTitleContainingIgnoreCase(String title, Pageable pageable);

    /**
     * Events with a client.
     */
    Page<Event> findByClientId(Long clientId, Pageable pageable);

    /**
     * Events an employee attends.
     */
    @Query(value = "SELECT e FROM Event e JOIN e.attendees a WHERE a.id = :employeeId",
           countQuery = "SELECT COUNT(e) FROM Event e JOIN e.attendees a WHERE a.id = :employeeId")
    Page<Event> findByAttendeeId(@Param("employeeId") Long employeeId, Pageable pageable);

    // ── Reminders (EventReminderScheduler) ──────────────────────────────────────

    /** Events starting in {@code [from, to)} whose 24 h reminder has not gone out. */
    @Query("SELECT e FROM Event e WHERE e.startTime >= :from AND e.startTime < :to "
            + "AND e.reminder24hSentAt IS NULL ORDER BY e.startTime")
    List<Event> findEventsDueFor24hReminder(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    /** Events starting in {@code [from, to)} whose 1 h reminder has not gone out. */
    @Query("SELECT e FROM Event e WHERE e.startTime >= :from AND e.startTime < :to "
            + "AND e.reminder1hSentAt IS NULL ORDER BY e.startTime")
    List<Event> findEventsDueFor1hReminder(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    /** Records the 24 h reminder in its own read-write transaction (the scheduler reads in a read-only one). */
    @Modifying
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @Query("UPDATE Event e SET e.reminder24hSentAt = :at WHERE e.id = :id")
    int markReminder24hSent(@Param("id") Long id, @Param("at") LocalDateTime at);

    /**
     * Records the 1 h reminder, and the 24 h one if it never went out (an event created less than a day ahead
     * gets only the 1 h reminder once it is that close).
     */
    @Modifying
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @Query("UPDATE Event e SET e.reminder1hSentAt = :at, "
            + "e.reminder24hSentAt = COALESCE(e.reminder24hSentAt, :at) WHERE e.id = :id")
    int markReminder1hSent(@Param("id") Long id, @Param("at") LocalDateTime at);
}
