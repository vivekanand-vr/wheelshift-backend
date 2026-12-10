package com.wheelshiftpro.controller;

import com.wheelshiftpro.dto.request.FileUploadRequest;
import com.wheelshiftpro.dto.response.FileBatchUploadResponse;
import com.wheelshiftpro.dto.response.FileMetadataResponse;
import com.wheelshiftpro.enums.FileType;
import com.wheelshiftpro.exception.InvalidFileSignatureException;
import com.wheelshiftpro.utils.FileContentTypes;
import com.wheelshiftpro.utils.FileUrlBuilder;
import com.wheelshiftpro.service.FileStorageService;
import com.wheelshiftpro.dto.response.ApiResponse;
import com.wheelshiftpro.dto.response.PageResponse;
import com.wheelshiftpro.security.Perm;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * REST Controller for file storage operations.
 * Provides endpoints for uploading, downloading, and managing files.
 */
@RestController
@RequestMapping("/api/v1/files")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "File Storage", description = "Endpoints for file storage and management")
public class FileStorageController {

    private final FileStorageService fileStorageService;

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('" + Perm.FILES_UPLOAD + "')")
    @Operation(
            summary = "Upload a single file",
            description = "Upload a file and get back the file ID and public URL. Files are automatically segregated by type."
    )
    @ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "201",
                    description = "File uploaded successfully"
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400",
                    description = "Invalid file or file validation failed"
            )
    })
    public ResponseEntity<ApiResponse<FileMetadataResponse>> uploadFile(
            @Parameter(description = "File to upload", required = true)
            @RequestParam("file") MultipartFile file,
            
            @Parameter(description = "Upload source (e.g., car_images, documents)")
            @RequestParam(required = false) String uploadSource,
            
            @Parameter(description = "User who uploaded the file")
            @RequestParam(required = false) String uploadedBy,
            
            @Parameter(description = "Additional metadata as JSON string")
            @RequestParam(required = false) String additionalMetadata) {

        FileUploadRequest request = FileUploadRequest.builder()
                .uploadSource(uploadSource)
                .uploadedBy(uploadedBy)
                .additionalMetadata(additionalMetadata)
                .build();

        FileMetadataResponse response = fileStorageService.uploadFile(file, request);

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("File uploaded successfully", response));
    }

    @PostMapping(value = "/upload/batch", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('" + Perm.FILES_UPLOAD + "')")
    @Operation(
            summary = "Upload multiple files in batch",
            description = "Upload multiple files at once. Returns details about successful and failed uploads."
    )
    @ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200",
                    description = "Batch upload completed (may include partial failures)"
            )
    })
    public ResponseEntity<ApiResponse<FileBatchUploadResponse>> uploadFiles(
            @Parameter(description = "Files to upload", required = true)
            @RequestParam("files") MultipartFile[] files,
            
            @Parameter(description = "Upload source (e.g., car_images, documents)")
            @RequestParam(required = false) String uploadSource,
            
            @Parameter(description = "User who uploaded the files")
            @RequestParam(required = false) String uploadedBy,
            
            @Parameter(description = "Additional metadata as JSON string")
            @RequestParam(required = false) String additionalMetadata) {

        FileUploadRequest request = FileUploadRequest.builder()
                .uploadSource(uploadSource)
                .uploadedBy(uploadedBy)
                .additionalMetadata(additionalMetadata)
                .build();

        FileBatchUploadResponse response = fileStorageService.uploadFiles(files, request);

        return ResponseEntity.ok(ApiResponse.success("Batch upload completed", response));
    }

    @GetMapping("/{fileId}")
    @PreAuthorize("hasAuthority('" + Perm.FILES_READ + "')")
    @Operation(
            description = "Download or stream a file using its unique file ID"
    )
    @ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200",
                    description = "File retrieved successfully",
                    content = @Content(mediaType = MediaType.APPLICATION_OCTET_STREAM_VALUE)
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404",
                    description = "File not found"
            )
    })
    public ResponseEntity<Resource> downloadFile(
            @Parameter(description = "Unique file identifier", required = true)
            @PathVariable String fileId,
            
            @Parameter(description = "Force download instead of inline display")
            @RequestParam(defaultValue = "false") boolean download) {

        return serveFile(fileId, download, false);
    }

    @GetMapping("/public/{fileId}")
    @Operation(
            summary = "Download a file via signed URL",
            description = "No Authorization header required. Serves the file when `exp` has not passed and `sig` "
                    + "is a valid HMAC issued by the API (every *Url field in API responses is such a URL). "
                    + "Returns 403 INVALID_FILE_SIGNATURE otherwise."
    )
    public ResponseEntity<Resource> downloadFileWithSignature(
            @Parameter(description = "Unique file identifier", required = true)
            @PathVariable String fileId,
            @Parameter(description = "Expiry (epoch seconds)", required = true)
            @RequestParam long exp,
            @Parameter(description = "URL signature", required = true)
            @RequestParam String sig,
            @Parameter(description = "Force download instead of inline display")
            @RequestParam(defaultValue = "false") boolean download) {

        if (!FileUrlBuilder.verifySignedUrl(fileId, exp, sig)) {
            throw new InvalidFileSignatureException("File link is invalid or has expired");
        }
        return serveFile(fileId, download, true);
    }

    /**
     * Serves a stored file. The response never trusts what the uploader declared:
     * <ul>
     *   <li>{@code Content-Type} comes from a server-side allow-list keyed by the stored extension
     *       ({@link FileContentTypes}); unknown types are {@code application/octet-stream};</li>
     *   <li>only passive types (images, PDF, plain text) may be shown inline; everything else, including SVG
     *       files uploaded before SVG was refused, is always an attachment;</li>
     *   <li>a restrictive {@code Content-Security-Policy} stops a file from running scripts in the API's origin
     *       (PDFs get no {@code sandbox}, which would stop browsers' built-in viewers from showing them);</li>
     *   <li>the file name is encoded per RFC 6266 ({@code filename*=UTF-8''...}), so quotes and non-ASCII
     *       characters cannot break the header.</li>
     * </ul>
     */
    private ResponseEntity<Resource> serveFile(String fileId, boolean download, boolean signed) {
        Resource resource = fileStorageService.getFileAsResource(fileId);
        FileMetadataResponse metadata = fileStorageService.getFileMetadata(fileId);

        String extension = metadata.getFileExtension() != null
                ? metadata.getFileExtension()
                : FileContentTypes.extensionOf(metadata.getOriginalFilename());
        boolean inline = !download && FileContentTypes.isInlineSafe(extension);

        HttpHeaders headers = new HttpHeaders();
        headers.add("X-Content-Type-Options", "nosniff");
        headers.add("Content-Security-Policy", "pdf".equalsIgnoreCase(extension)
                ? "default-src 'none'; img-src 'self'; style-src 'unsafe-inline'; object-src 'self'"
                : "default-src 'none'; img-src 'self'; style-src 'unsafe-inline'; sandbox");
        if (signed) {
            // Signed URLs are stable within an expiry bucket, so browsers may cache them privately.
            headers.setCacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate());
        }
        headers.setContentDisposition(contentDisposition(inline, metadata.getOriginalFilename(), fileId));
        fileStorageService.recordAccess(fileId, download, signed);

        return ResponseEntity.ok()
                .headers(headers)
                .contentType(MediaType.parseMediaType(FileContentTypes.contentTypeFor(extension)))
                .body(resource);
    }

    static ContentDisposition contentDisposition(boolean inline, String originalFilename, String fallbackName) {
        String name = StringUtils.hasText(originalFilename) ? originalFilename : fallbackName;
        return (inline ? ContentDisposition.inline() : ContentDisposition.attachment())
                .filename(name, StandardCharsets.UTF_8)
                .build();
    }

    @GetMapping("/{fileId}/metadata")
    @PreAuthorize("hasAuthority('" + Perm.FILES_READ + "')")
    @Operation(
            summary = "Get file metadata",
            description = "Retrieve metadata information for a file without downloading it"
    )
    @ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200",
                    description = "Metadata retrieved successfully"
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404",
                    description = "File not found"
            )
    })
    public ResponseEntity<ApiResponse<FileMetadataResponse>> getFileMetadata(
            @Parameter(description = "Unique file identifier", required = true)
            @PathVariable String fileId) {

        FileMetadataResponse response = fileStorageService.getFileMetadata(fileId);
        return ResponseEntity.ok(ApiResponse.success("File metadata retrieved", response));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('" + Perm.FILES_READ + "')")
    @Operation(
            description = "Retrieve all files with pagination"
    )
    public ResponseEntity<ApiResponse<PageResponse<FileMetadataResponse>>> getAllFiles(
            @ParameterObject @PageableDefault(size = 20)
            Pageable pageable) {

        Page<FileMetadataResponse> response = fileStorageService.getAllFiles(pageable);
        return ResponseEntity.ok(ApiResponse.success("Files retrieved successfully", PageResponse.from(response)));
    }

    @GetMapping("/type/{fileType}")
    @PreAuthorize("hasAuthority('" + Perm.FILES_READ + "')")
    @Operation(
            description = "Retrieve files of a specific type (IMAGE, PDF, EXCEL, CSV, DOCUMENT, OTHER)"
    )
    public ResponseEntity<ApiResponse<PageResponse<FileMetadataResponse>>> getFilesByType(
            @Parameter(description = "Type of files to retrieve", required = true)
            @PathVariable FileType fileType,
            
            @ParameterObject @PageableDefault(size = 20)
            Pageable pageable) {

        Page<FileMetadataResponse> response = fileStorageService.getFilesByType(fileType, pageable);
        return ResponseEntity.ok(ApiResponse.success(
                "Files of type " + fileType + " retrieved successfully", PageResponse.from(response)));
    }

    @GetMapping("/source/{uploadSource}")
    @PreAuthorize("hasAuthority('" + Perm.FILES_READ + "')")
    @Operation(
            description = "Retrieve files from a specific upload source"
    )
    public ResponseEntity<ApiResponse<PageResponse<FileMetadataResponse>>> getFilesByUploadSource(
            @Parameter(description = "Upload source identifier", required = true)
            @PathVariable String uploadSource,
            
            @ParameterObject @PageableDefault(size = 20)
            Pageable pageable) {

        Page<FileMetadataResponse> response = fileStorageService.getFilesByUploadSource(uploadSource, pageable);
        return ResponseEntity.ok(ApiResponse.success(
                "Files from source " + uploadSource + " retrieved successfully", PageResponse.from(response)));
    }

    @GetMapping("/user/{uploadedBy}")
    @PreAuthorize("hasAuthority('" + Perm.FILES_READ + "')")
    @Operation(
            description = "Retrieve files uploaded by a specific user"
    )
    public ResponseEntity<ApiResponse<PageResponse<FileMetadataResponse>>> getFilesByUploadedBy(
            @Parameter(description = "Username or user identifier", required = true)
            @PathVariable String uploadedBy,
            
            @ParameterObject @PageableDefault(size = 20)
            Pageable pageable) {

        Page<FileMetadataResponse> response = fileStorageService.getFilesByUploadedBy(uploadedBy, pageable);
        return ResponseEntity.ok(ApiResponse.success(
                "Files uploaded by " + uploadedBy + " retrieved successfully", PageResponse.from(response)));
    }

    @PostMapping("/batch-metadata")
    @PreAuthorize("hasAuthority('" + Perm.FILES_READ + "')")
    @Operation(
            description = "Retrieve metadata for multiple files by their IDs"
    )
    public ResponseEntity<ApiResponse<List<FileMetadataResponse>>> getFilesByIds(
            @Parameter(description = "List of file IDs", required = true)
            @RequestBody List<String> fileIds) {

        List<FileMetadataResponse> response = fileStorageService.getFilesByIds(fileIds);
        return ResponseEntity.ok(ApiResponse.success("File metadata retrieved successfully", response));
    }

    @DeleteMapping("/{fileId}/soft")
    @PreAuthorize("hasAuthority('" + Perm.FILES_DELETE + "')")
    @Operation(
            summary = "Soft delete a file",
            description = "Mark a file as deleted without removing it from storage"
    )
    @ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200",
                    description = "File soft deleted successfully"
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404",
                    description = "File not found"
            )
    })
    public ResponseEntity<ApiResponse<Void>> softDeleteFile(
            @Parameter(description = "Unique file identifier", required = true)
            @PathVariable String fileId) {

        fileStorageService.softDeleteFile(fileId);
        return ResponseEntity.ok(ApiResponse.success("File soft deleted successfully", null));
    }

    @DeleteMapping("/{fileId}/hard")
    @PreAuthorize("hasAuthority('" + Perm.FILES_DELETE + "')")
    @Operation(
            summary = "Hard delete a file",
            description = "Permanently delete a file from storage and database"
    )
    @ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200",
                    description = "File hard deleted successfully"
            ),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404",
                    description = "File not found"
            )
    })
    public ResponseEntity<ApiResponse<Void>> hardDeleteFile(
            @Parameter(description = "Unique file identifier", required = true)
            @PathVariable String fileId) {

        fileStorageService.hardDeleteFile(fileId);
        return ResponseEntity.ok(ApiResponse.success("File hard deleted successfully", null));
    }

    @PutMapping("/{fileId}/archive")
    @PreAuthorize("hasAuthority('" + Perm.FILES_ARCHIVE + "')")
    @Operation(
            description = "Mark a file as archived"
    )
    public ResponseEntity<ApiResponse<Void>> archiveFile(
            @Parameter(description = "Unique file identifier", required = true)
            @PathVariable String fileId) {

        fileStorageService.archiveFile(fileId);
        return ResponseEntity.ok(ApiResponse.success("File archived successfully", null));
    }

    @PutMapping("/{fileId}/restore")
    @PreAuthorize("hasAuthority('" + Perm.FILES_ARCHIVE + "')")
    @Operation(
            description = "Restore a deleted or archived file to active status"
    )
    public ResponseEntity<ApiResponse<Void>> restoreFile(
            @Parameter(description = "Unique file identifier", required = true)
            @PathVariable String fileId) {

        fileStorageService.restoreFile(fileId);
        return ResponseEntity.ok(ApiResponse.success("File restored successfully", null));
    }

    @GetMapping("/{fileId}/access-log")
    @PreAuthorize("hasAuthority('" + Perm.FILES_ADMIN + "')")
    @Operation(summary = "File access log",
            description = "Who uploaded, viewed, downloaded or deleted the file (BL 15.3), newest first")
    public ResponseEntity<ApiResponse<Page<com.wheelshiftpro.dto.response.FileAccessLogResponse>>> getFileAccessLog(
            @Parameter(description = "File ID") @PathVariable String fileId,
            @ParameterObject @PageableDefault(size = 50) Pageable pageable) {
        return ResponseEntity.ok(ApiResponse.success(fileStorageService.getAccessLog(fileId, pageable)));
    }

    @GetMapping("/statistics")
    @PreAuthorize("hasAuthority('" + Perm.FILES_ADMIN + "')")
    @Operation(
            description = "Retrieve storage usage statistics including counts and sizes by file type"
    )
    public ResponseEntity<ApiResponse<Map<String, Object>>> getStorageStatistics() {
        Map<String, Object> stats = fileStorageService.getStorageStatistics();
        return ResponseEntity.ok(ApiResponse.success("Storage statistics retrieved successfully", stats));
    }

    @PostMapping("/cleanup")
    @PreAuthorize("hasAuthority('" + Perm.FILES_ADMIN + "')")
    @Operation(
            description = "Remove files that have been marked as deleted for more than the specified number of days"
    )
    public ResponseEntity<ApiResponse<Map<String, Integer>>> cleanupOldDeletedFiles(
            @Parameter(description = "Number of days old to consider for cleanup")
            @RequestParam(defaultValue = "30") int daysOld) {

        int cleanedCount = fileStorageService.cleanupOldDeletedFiles(daysOld);
        Map<String, Integer> result = Map.of("filesRemoved", cleanedCount);
        return ResponseEntity.ok(ApiResponse.success(
                "Cleanup completed. " + cleanedCount + " files removed", result));
    }
}