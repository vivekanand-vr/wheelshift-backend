package com.wheelshiftpro.controller;

import com.wheelshiftpro.dto.response.ApiResponse;
import com.wheelshiftpro.dto.response.meta.EnumValueResponse;
import com.wheelshiftpro.dto.response.meta.FileTypeInfoResponse;
import com.wheelshiftpro.service.MetaService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Reference data for clients: enum values with display labels and file upload rules.
 * Responses only change on deploy, so they are browser-cacheable for an hour.
 */
@RestController
@RequestMapping("/api/v1/meta")
@RequiredArgsConstructor
@Tag(name = "Metadata", description = "Enum values and upload rules for building forms and filters")
public class MetaController {

    private static final CacheControl ONE_HOUR = CacheControl.maxAge(Duration.ofHours(1)).cachePrivate();

    private final MetaService metaService;

    @GetMapping("/enums")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List enums",
               description = "Every user-facing enum keyed by name (e.g. CarStatus), values in declaration order "
                       + "with a default English label: {\"CarStatus\": [{\"value\": \"AVAILABLE\", \"label\": \"Available\"}]}")
    public ResponseEntity<ApiResponse<Map<String, List<EnumValueResponse>>>> getEnums() {
        return ResponseEntity.ok().cacheControl(ONE_HOUR).body(ApiResponse.success(metaService.getEnums()));
    }

    @GetMapping("/file-types")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List file upload rules",
               description = "Allowed extensions, MIME types and max size per file type, for client-side validation")
    public ResponseEntity<ApiResponse<List<FileTypeInfoResponse>>> getFileTypes() {
        return ResponseEntity.ok().cacheControl(ONE_HOUR).body(ApiResponse.success(metaService.getFileTypes()));
    }
}
