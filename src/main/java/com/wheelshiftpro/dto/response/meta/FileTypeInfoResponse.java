package com.wheelshiftpro.dto.response.meta;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Upload rules for one file type, so clients can validate before uploading.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FileTypeInfoResponse {
    private String type;
    private String description;
    private List<String> allowedExtensions;
    private List<String> allowedMimeTypes;
    private long maxSizeBytes;
}
