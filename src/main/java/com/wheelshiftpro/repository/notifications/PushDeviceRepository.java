package com.wheelshiftpro.repository.notifications;

import com.wheelshiftpro.entity.notifications.PushDevice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PushDeviceRepository extends JpaRepository<PushDevice, Long> {

    Optional<PushDevice> findByTokenHash(String tokenHash);

    /** The active employee's phones whose session has not been revoked. */
    @Query("SELECT d FROM PushDevice d JOIN d.employee e WHERE e.id = :employeeId AND d.tokenVersion = e.tokenVersion "
            + "AND e.status = com.wheelshiftpro.enums.EmployeeStatus.ACTIVE ORDER BY d.registeredAt DESC, d.id DESC")
    List<PushDevice> findReachable(@Param("employeeId") Long employeeId);

    @Modifying
    @Query("DELETE FROM PushDevice d WHERE d.id = :id AND d.employee.id = :employeeId")
    int deleteOwn(@Param("id") Long id, @Param("employeeId") Long employeeId);

    @org.springframework.transaction.annotation.Transactional
    @Modifying
    @Query("DELETE FROM PushDevice d WHERE d.tokenHash = :tokenHash")
    int deleteByTokenHash(@Param("tokenHash") String tokenHash);
}
