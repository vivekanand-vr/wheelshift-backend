package com.wheelshiftpro.repository;

import com.wheelshiftpro.entity.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, Long> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    /** Ends the session of one device. */
    @Modifying
    @Query("DELETE FROM RefreshToken t WHERE t.familyId = :familyId")
    int deleteByFamilyId(@Param("familyId") String familyId);

    /** Housekeeping: the employee's tokens that can no longer be used. */
    @Modifying
    @Query("DELETE FROM RefreshToken t WHERE t.employee.id = :employeeId "
            + "AND (t.expiresAt < :now OR t.tokenVersion <> :currentVersion)")
    int deleteUnusable(@Param("employeeId") Long employeeId, @Param("now") LocalDateTime now,
                       @Param("currentVersion") int currentVersion);
}
