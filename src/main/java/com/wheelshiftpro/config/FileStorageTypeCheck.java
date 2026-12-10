package com.wheelshiftpro.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Fails startup on an unknown {@code file.storage.type} with a clear message (otherwise no storage backend bean
 * exists and the failure names a missing bean). Supported: {@code local} (default) and {@code s3}.
 */
@Component
public class FileStorageTypeCheck {

    static final Set<String> SUPPORTED = Set.of("local", "s3");

    public FileStorageTypeCheck(@Value("${file.storage.type:local}") String type) {
        check(type);
    }

    static void check(String type) {
        if (type == null || !SUPPORTED.contains(type.trim())) {
            throw new IllegalStateException("file.storage.type must be one of " + SUPPORTED + " but was '" + type + "'");
        }
    }
}
