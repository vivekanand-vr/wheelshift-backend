package com.wheelshiftpro.dto.response;

import com.wheelshiftpro.enums.FileAccessType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** One row of a file's access log ({@code GET /api/v1/files/{fileId}/access-log}). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FileAccessLogResponse {
    private Long id;
    private String fileId;
    private FileAccessType accessType;
    private String accessedBy;
    private String ipAddress;
    private String userAgent;
    private LocalDateTime accessedAt;
}
