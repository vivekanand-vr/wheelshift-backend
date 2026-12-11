package com.wheelshiftpro.service.storage;

import org.springframework.core.io.Resource;

import java.io.InputStream;

/**
 * Where uploaded file bytes live. {@code FileStorageServiceImpl} keeps the metadata (database) and talks to the
 * bytes only through this interface; the implementation is chosen by {@code file.storage.type}:
 * {@code local} ({@link LocalFileStorageBackend}, the default) or {@code s3} ({@link S3FileStorageBackend}).
 *
 * <p>A {@code key} is the file's {@code storagePath} as stored in {@code file_metadata}, e.g.
 * {@code images/3f1c….jpg}: a relative path on disk, an object key in the bucket.
 */
public interface FileStorageBackend {

    /** {@code local} or {@code s3}. */
    String type();

    /** Stores {@code content} ({@code size} bytes) under {@code key}, replacing anything already there. */
    void store(String key, InputStream content, long size, String contentType);

    /**
     * The stored bytes as a readable resource.
     *
     * @throws com.wheelshiftpro.exception.FileStorageException when nothing is stored under {@code key}
     */
    Resource load(String key);

    /** Deletes the bytes under {@code key}; deleting a missing key is not an error. */
    void delete(String key);

    boolean exists(String key);
}
