package com.wheelshiftpro.repository;

import java.util.Collection;
import com.wheelshiftpro.entity.Reservation;
import com.wheelshiftpro.enums.ReservationStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Repository interface for Reservation entity.
 */
@Repository
public interface ReservationRepository extends JpaRepository<Reservation, Long>, JpaSpecificationExecutor<Reservation> {

    /**
     * Check whether a car has a reservation in one of the given statuses
     * (pass PENDING/CONFIRMED for "active"). A car may have many past reservations.
     */
    boolean existsByCarIdAndStatusIn(Long carId, Collection<ReservationStatus> statuses);

    /**
     * Reservations of a car in one of the given statuses.
     */
    List<Reservation> findByCarIdAndStatusIn(Long carId, Collection<ReservationStatus> statuses);

    /**
     * Check whether a motorcycle has a reservation in one of the given statuses
     * (pass PENDING/CONFIRMED for "active").
     */
    boolean existsByMotorcycleIdAndStatusIn(Long motorcycleId, Collection<ReservationStatus> statuses);

    /**
     * Reservations of a motorcycle in one of the given statuses.
     */
    List<Reservation> findByMotorcycleIdAndStatusIn(Long motorcycleId, Collection<ReservationStatus> statuses);

    /**
     * Find reservations by client.
     */
    Page<Reservation> findByClientId(Long clientId, Pageable pageable);

    /**
     * Find reservations by status.
     */
    Page<Reservation> findByStatus(ReservationStatus status, Pageable pageable);

    /**
     * Find active reservations (pending or confirmed).
     */
    @Query("SELECT r FROM Reservation r WHERE r.status IN ('PENDING', 'CONFIRMED')")
    Page<Reservation> findActiveReservations(Pageable pageable);

    /**
     * Find expired reservations that need status update.
     */
    @Query("SELECT r FROM Reservation r WHERE r.expiryDate < :currentTime AND r.status IN ('PENDING', 'CONFIRMED')")
    List<Reservation> findExpiredReservations(@Param("currentTime") LocalDateTime currentTime);

    /** Active reservations expiring in {@code (from, to]} whose expiry reminder has not gone out. */
    @Query("SELECT r FROM Reservation r WHERE r.expiryDate > :from AND r.expiryDate <= :to "
            + "AND r.status IN ('PENDING', 'CONFIRMED') AND r.expiryReminderSentAt IS NULL")
    List<Reservation> findDueForExpiryReminder(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    /**
     * Find reservations expiring soon (for notifications).
     */
    @Query("SELECT r FROM Reservation r WHERE r.expiryDate BETWEEN :startTime AND :endTime AND r.status = 'CONFIRMED'")
    List<Reservation> findReservationsExpiringSoon(@Param("startTime") LocalDateTime startTime, 
                                                     @Param("endTime") LocalDateTime endTime);

    /**
     * Count reservations by status.
     */
    long countByStatus(ReservationStatus status);

    /**
     * Find reservations by status and expiry date before.
     */
    List<Reservation> findByStatusAndExpiryDateBefore(ReservationStatus status, LocalDateTime date);
}
