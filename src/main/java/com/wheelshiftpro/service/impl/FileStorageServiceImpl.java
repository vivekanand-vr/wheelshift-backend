package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.utils.FileContentTypes;

import com.wheelshiftpro.dto.request.FileUploadRequest;
import com.wheelshiftpro.dto.response.FileBatchUploadResponse;
import com.wheelshiftpro.dto.response.FileMetadataResponse;
import com.wheelshiftpro.entity.FileMetadata;
import com.wheelshiftpro.enums.FileStatus;
import com.wheelshiftpro.enums.FileType;
import com.wheelshiftpro.exception.FileStorageException;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.mapper.FileMetadataMapper;
import com.wheelshiftpro.repository.FileMetadataRepository;
import com.wheelshiftpro.service.FileStorageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import com.wheelshiftpro.service.storage.FileStorageBackend;
import com.wheelshiftpro.service.FileAccessLogger;
import com.wheelshiftpro.repository.FileAccessLogRepository;
import com.wheelshiftpro.dto.response.FileAccessLogResponse;
import com.wheelshiftpro.enums.FileAccessType;
import java.io.InputStream;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.security.EmployeeUserDetails;
import com.wheelshiftpro.service.AuditService;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
/**
 * Implementation of FileStorageService.
 * Handles file upload, storage, retrieval, and management operations.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(rollbackFor = Exception.class)
public class FileStorageServiceImpl implements FileStorageService {

    private final FileMetadataRepository fileMetadataRepository;
    private final FileMetadataMapper fileMetadataMapper;
    private final EmployeeRepository employeeRepository;
    private final AuditService auditService;
    private final FileStorageBackend storageBackend;
    private final FileAccessLogger fileAccessLogger;
    private final FileAccessLogRepository fileAccessLogRepository;

    @Value("${file.storage.base-url:/api/v1/files}")
    private String baseUrl;

    @Override
    public FileMetadataResponse uploadFile(MultipartFile file, FileUploadRequest request) {
        log.info("Starting file upload: {}", file.getOriginalFilename());

        // Validate file
        if (file.isEmpty()) {
            throw new FileStorageException("Cannot upload empty file");
        }

        // Extract file information
        String originalFilename = StringUtils.cleanPath(Objects.requireNonNull(file.getOriginalFilename()));
        String fileExtension = getFileExtension(originalFilename);
        FileType fileType = FileType.fromExtension(fileExtension);

        // Validate file
        validateFile(file, fileType);

        // Generate unique file ID and stored filename
        String fileId = UUID.randomUUID().toString();
        String storedFilename = generateStoredFilename(fileId, fileExtension);

        // Storage key = relative path, segregated by file type (a path on disk, an object key in S3)
        String relativePath = fileType.getStoragePath() + "/" + storedFilename;
        String contentType = FileContentTypes.contentTypeFor(fileExtension);

        try (InputStream content = file.getInputStream()) {
            storageBackend.store(relativePath, content, file.getSize(), contentType);
            log.info("File stored successfully ({}): {}", storageBackend.type(), relativePath);
        } catch (IOException e) {
            throw new FileStorageException("Could not store file: " + originalFilename, e);
        }

        // Build public URL
        String publicUrl = buildPublicUrl(fileId);

        // Create file metadata
        FileMetadata fileMetadata = FileMetadata.builder()
                .fileId(fileId)
                .originalFilename(originalFilename)
                .storedFilename(storedFilename)
                .fileType(fileType)
                // Server-chosen type: the client's Content-Type header is not trusted
                .mimeType(contentType)
                .fileSize(file.getSize())
                .fileExtension(fileExtension)
                .storagePath(relativePath)
                .publicUrl(publicUrl)
                .uploadSource(request != null ? request.getUploadSource() : null)
                .uploadedBy(request != null ? request.getUploadedBy() : null)
                .status(FileStatus.ACTIVE)
                .metadataJson(request != null ? request.getAdditionalMetadata() : null)
                .build();

        // Save to database
        FileMetadata saved = fileMetadataRepository.save(fileMetadata);
        log.info("File metadata saved with ID: {}", fileId);

        auditService.log(AuditCategory.SYSTEM, saved.getId(), "UPLOAD", AuditLevel.REGULAR,
                resolveCurrentEmployee(), "File: " + fileId + " (" + fileType + ", " + file.getSize() + " bytes)");
        fileAccessLogger.record(fileId, FileAccessType.UPLOAD, false);

        return fileMetadataMapper.toResponse(saved);
    }

    @Override
    public FileBatchUploadResponse uploadFiles(MultipartFile[] files, FileUploadRequest request) {
        log.info("Starting batch upload of {} files", files.length);

        List<FileMetadataResponse.Simplified> successfulUploads = new ArrayList<>();
        List<FileBatchUploadResponse.FileUploadError> failures = new ArrayList<>();

        for (MultipartFile file : files) {
            try {
                FileMetadataResponse response = uploadFile(file, request);
                successfulUploads.add(fileMetadataMapper.toSimplifiedResponse(
                        fileMetadataRepository.findByFileId(response.getFileId())
                                .orElseThrow(() -> new ResourceNotFoundException("File", "fileId", response.getFileId()))
                ));
            } catch (Exception e) {
                log.error("Failed to upload file: {}", file.getOriginalFilename(), e);
                failures.add(FileBatchUploadResponse.FileUploadError.builder()
                        .filename(file.getOriginalFilename())
                        .errorMessage(e.getMessage())
                        .build());
            }
        }

        log.info("Batch upload completed. Success: {}, Failures: {}", 
                successfulUploads.size(), failures.size());

        return FileBatchUploadResponse.builder()
                .totalFiles(files.length)
                .successCount(successfulUploads.size())
                .failureCount(failures.size())
                .successfulUploads(successfulUploads)
                .failures(failures)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public FileMetadataResponse getFileMetadata(String fileId) {
        log.debug("Retrieving metadata for file ID: {}", fileId);
        
        FileMetadata fileMetadata = fileMetadataRepository.findByFileId(fileId)
                .orElseThrow(() -> new ResourceNotFoundException("File", "fileId", fileId));
        
        return fileMetadataMapper.toResponse(fileMetadata);
    }

    @Override
    @Transactional(readOnly = true)
    public Resource getFileAsResource(String fileId) {
        log.debug("Retrieving file as resource for file ID: {}", fileId);
        
        FileMetadata fileMetadata = fileMetadataRepository.findByFileIdAndStatus(fileId, FileStatus.ACTIVE)
                .orElseThrow(() -> new ResourceNotFoundException("File", "fileId", fileId));

        return storageBackend.load(fileMetadata.getStoragePath());
    }

    @Override
    @Transactional(readOnly = true)
    public Page<FileMetadataResponse> getAllFiles(Pageable pageable) {
        log.debug("Retrieving all files with pagination");
        
        return fileMetadataRepository.findAll(pageable)
                .map(fileMetadataMapper::toResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<FileMetadataResponse> getFilesByType(FileType fileType, Pageable pageable) {
        log.debug("Retrieving files by type: {}", fileType);
        
        return fileMetadataRepository.findByFileTypeAndStatus(fileType, FileStatus.ACTIVE, pageable)
                .map(fileMetadataMapper::toResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<FileMetadataResponse> getFilesByUploadSource(String uploadSource, Pageable pageable) {
        log.debug("Retrieving files by upload source: {}", uploadSource);
        
        return fileMetadataRepository.findByUploadSource(uploadSource, pageable)
                .map(fileMetadataMapper::toResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<FileMetadataResponse> getFilesByUploadedBy(String uploadedBy, Pageable pageable) {
        log.debug("Retrieving files uploaded by: {}", uploadedBy);
        
        return fileMetadataRepository.findByUploadedBy(uploadedBy, pageable)
                .map(fileMetadataMapper::toResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public List<FileMetadataResponse> getFilesByIds(List<String> fileIds) {
        log.debug("Retrieving files by IDs: {}", fileIds);
        
        List<FileMetadata> files = fileMetadataRepository.findByFileIdIn(fileIds);
        return fileMetadataMapper.toResponseList(files);
    }

    @Override
    public void softDeleteFile(String fileId) {
        log.info("Soft deleting file: {}", fileId);
        
        FileMetadata fileMetadata = fileMetadataRepository.findByFileId(fileId)
                .orElseThrow(() -> new ResourceNotFoundException("File", "fileId", fileId));
        
        fileMetadata.markAsDeleted();
        fileMetadataRepository.save(fileMetadata);

        auditService.log(AuditCategory.SYSTEM, fileMetadata.getId(), "SOFT_DELETE", AuditLevel.HIGH,
                resolveCurrentEmployee(), "File soft-deleted: " + fileId);
        fileAccessLogger.record(fileId, FileAccessType.DELETE, false);

        log.info("File soft deleted successfully: {}", fileId);
    }

    @Override
    public void hardDeleteFile(String fileId) {
        log.info("Hard deleting file: {}", fileId);
        
        FileMetadata fileMetadata = fileMetadataRepository.findByFileId(fileId)
                .orElseThrow(() -> new ResourceNotFoundException("File", "fileId", fileId));
        
        // Delete the stored bytes (local disk or S3)
        storageBackend.delete(fileMetadata.getStoragePath());
        log.info("Stored file deleted ({}): {}", storageBackend.type(), fileMetadata.getStoragePath());
        
        // Delete from database
        auditService.log(AuditCategory.SYSTEM, fileMetadata.getId(), "HARD_DELETE", AuditLevel.HIGH,
                resolveCurrentEmployee(), "File hard-deleted: " + fileId);

        fileMetadataRepository.delete(fileMetadata);
        log.info("File hard deleted successfully: {}", fileId);
    }

    @Override
    public void recordAccess(String fileId, boolean download, boolean signed) {
        fileAccessLogger.record(fileId, download ? FileAccessType.DOWNLOAD : FileAccessType.VIEW, signed);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<FileAccessLogResponse> getAccessLog(String fileId, Pageable pageable) {
        if (!fileMetadataRepository.existsByFileId(fileId)) {
            throw new ResourceNotFoundException("File", "fileId", fileId);
        }
        return fileAccessLogRepository.findByFileIdOrderByAccessedAtDesc(fileId, pageable)
                .map(entry -> FileAccessLogResponse.builder()
                        .id(entry.getId())
                        .fileId(entry.getFileId())
                        .accessType(entry.getAccessType())
                        .accessedBy(entry.getAccessedBy())
                        .ipAddress(entry.getIpAddress())
                        .userAgent(entry.getUserAgent())
                        .accessedAt(entry.getAccessedAt())
                        .build());
    }

    @Override
    public void archiveFile(String fileId) {
        log.info("Archiving file: {}", fileId);
        
        FileMetadata fileMetadata = fileMetadataRepository.findByFileId(fileId)
                .orElseThrow(() -> new ResourceNotFoundException("File", "fileId", fileId));
        
        fileMetadata.markAsArchived();
        fileMetadataRepository.save(fileMetadata);

        auditService.log(AuditCategory.SYSTEM, fileMetadata.getId(), "ARCHIVE", AuditLevel.REGULAR,
                resolveCurrentEmployee(), "File archived: " + fileId);

        log.info("File archived successfully: {}", fileId);
    }

    @Override
    public void restoreFile(String fileId) {
        log.info("Restoring file: {}", fileId);
        
        FileMetadata fileMetadata = fileMetadataRepository.findByFileId(fileId)
                .orElseThrow(() -> new ResourceNotFoundException("File", "fileId", fileId));
        
        fileMetadata.setStatus(FileStatus.ACTIVE);
        fileMetadataRepository.save(fileMetadata);

        auditService.log(AuditCategory.SYSTEM, fileMetadata.getId(), "RESTORE", AuditLevel.REGULAR,
                resolveCurrentEmployee(), "File restored: " + fileId);

        log.info("File restored successfully: {}", fileId);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Object> getStorageStatistics() {
        log.debug("Calculating storage statistics");
        
        Map<String, Object> stats = new HashMap<>();
        
        // Total files count
        long totalFiles = fileMetadataRepository.count();
        stats.put("totalFiles", totalFiles);
        
        // Total storage used
        Long totalStorage = fileMetadataRepository.calculateTotalStorage();
        stats.put("totalStorageBytes", totalStorage);
        stats.put("totalStorageMB", totalStorage / (1024.0 * 1024.0));
        stats.put("totalStorageGB", totalStorage / (1024.0 * 1024.0 * 1024.0));
        
        // Statistics by file type
        Map<String, Object> byType = new HashMap<>();
        for (FileType type : FileType.values()) {
            Map<String, Object> typeStats = new HashMap<>();
            Long count = fileMetadataRepository.countByFileTypeAndStatus(type, FileStatus.ACTIVE);
            Long storage = fileMetadataRepository.calculateTotalStorageByFileType(type);
            
            typeStats.put("count", count);
            typeStats.put("storageBytes", storage);
            typeStats.put("storageMB", storage / (1024.0 * 1024.0));
            
            byType.put(type.name(), typeStats);
        }
        stats.put("byFileType", byType);
        
        // Status breakdown
        Map<String, Long> byStatus = new HashMap<>();
        for (FileStatus status : FileStatus.values()) {
            Long count = fileMetadataRepository.countByStatus(status);
            byStatus.put(status.name(), count);
        }
        stats.put("byStatus", byStatus);
        
        return stats;
    }

    @Override
    public int cleanupOldDeletedFiles(int daysOld) {
        log.info("Cleaning up deleted files older than {} days", daysOld);
        
        LocalDateTime cutoffDate = LocalDateTime.now().minusDays(daysOld);
        
        // Find old deleted files
        Page<FileMetadata> deletedFiles = fileMetadataRepository.findByStatus(
                FileStatus.DELETED, 
                Pageable.unpaged()
        );
        
        int cleanedCount = 0;
        for (FileMetadata file : deletedFiles) {
            if (file.getUpdatedAt().isBefore(cutoffDate)) {
                try {
                    hardDeleteFile(file.getFileId());
                    cleanedCount++;
                } catch (Exception e) {
                    log.error("Failed to cleanup file: {}", file.getFileId(), e);
                }
            }
        }
        
        log.info("Cleanup completed. Removed {} files", cleanedCount);
        return cleanedCount;
    }

    @Override
    public void validateFile(MultipartFile file, FileType fileType) {
        // Check if file is empty
        if (file.isEmpty()) {
            throw new IllegalArgumentException("File is empty");
        }
        
        // Validate file size
        if (file.getSize() > fileType.getMaxSizeBytes()) {
            throw new IllegalArgumentException(
                    String.format("File size exceeds maximum allowed size of %d MB for %s files",
                            fileType.getMaxSizeBytes() / (1024 * 1024),
                            fileType.name())
            );
        }
        
        // Validate file extension
        String filename = file.getOriginalFilename();
        if (filename == null || filename.isEmpty()) {
            throw new IllegalArgumentException("Filename is empty");
        }
        
        String extension = getFileExtension(filename);
        // Active content (SVG, HTML, XML, JS) would run scripts in the API's origin when opened: refuse it
        // for every file type, OTHER included
        if (FileContentTypes.isBlockedExtension(extension) || FileContentTypes.isBlockedMimeType(file.getContentType())) {
            throw new IllegalArgumentException(String.format(
                    "Files of type .%s (%s) are not allowed: they can contain scripts",
                    extension, file.getContentType()));
        }
        if (!fileType.isExtensionAllowed(extension)) {
            throw new IllegalArgumentException(
                    String.format("File extension .%s is not allowed for %s files. Allowed: %s",
                            extension,
                            fileType.name(),
                            fileType.getAllowedExtensions())
            );
        }
        
        // Validate MIME type
        String mimeType = file.getContentType();
        if (mimeType != null && !fileType.isMimeTypeAllowed(mimeType)) {
            throw new IllegalArgumentException(
                    String.format("MIME type %s is not allowed for %s files",
                            mimeType,
                            fileType.name())
            );
        }
    }

    /**
     * Extract file extension from filename.
     */
    private String getFileExtension(String filename) {
        int lastDotIndex = filename.lastIndexOf('.');
        if (lastDotIndex == -1 || lastDotIndex == filename.length() - 1) {
            return "";
        }
        return filename.substring(lastDotIndex + 1).toLowerCase();
    }

    /**
     * Generate a unique stored filename with timestamp.
     */
    private String generateStoredFilename(String fileId, String extension) {
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
        return String.format("%s_%s.%s", timestamp, fileId, extension);
    }

    /**
     * Build public URL for accessing the file.
     */
    private String buildPublicUrl(String fileId) {
        return baseUrl + "/" + fileId;
    }

    private Employee resolveCurrentEmployee() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof EmployeeUserDetails u) {
            return employeeRepository.getReferenceById(u.getId());
        }
        return null;
    }
}