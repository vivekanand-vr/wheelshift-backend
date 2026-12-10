package com.wheelshiftpro.entity;

import com.wheelshiftpro.enums.FileAccessType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * One access to a stored file (BL 15.3): who, what, when, from where. Table {@code file_access_logs} (V12).
 * Rows are removed with their file ({@code ON DELETE CASCADE}), so a hard delete is recorded in the audit log.
 */
@Entity
@Table(name = "file_access_logs")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FileAccessLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "file_id", length = 64, nullable = false)
    private String fileId;

    @Enumerated(EnumType.STRING)
    @Column(name = "access_type", length = 20, nullable = false)
    private FileAccessType accessType;

    /** {@code employee:<id>}, or {@code signed-url} for the public signed route. */
    @Column(name = "accessed_by", length = 128)
    private String accessedBy;

    @Column(name = "ip_address", length = 45)
    private String ipAddress;

    @Column(name = "user_agent", columnDefinition = "TEXT")
    private String userAgent;

    @Column(name = "accessed_at", nullable = false)
    private LocalDateTime accessedAt;
}
