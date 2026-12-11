package com.wheelshiftpro.repository;

import com.wheelshiftpro.entity.PasswordResetToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, Long> {

    Optional<PasswordResetToken> findByTokenHash(String tokenHash);

    /** Removes every token of the employee (a new link replaces older ones; a used link ends all of them). */
    @Modifying
    @Query("DELETE FROM PasswordResetToken t WHERE t.employee.id = :employeeId")
    int deleteByEmployeeId(@Param("employeeId") Long employeeId);
}
