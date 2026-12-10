package com.wheelshiftpro.service.storage;

import com.wheelshiftpro.exception.FileStorageException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;

/**
 * Files on the local filesystem under {@code file.storage.base-path}. In a container this directory must be a
 * persistent volume (see the Dockerfile and docker-compose.yml), or every redeploy loses the uploads.
 */
@Component
@ConditionalOnProperty(name = "file.storage.type", havingValue = "local", matchIfMissing = true)
@Slf4j
public class LocalFileStorageBackend implements FileStorageBackend {

    private final Path root;

    public LocalFileStorageBackend(@Value("${file.storage.base-path:uploads}") String basePath) {
        this.root = Paths.get(basePath).toAbsolutePath().normalize();
        try {
            Files.createDirectories(root);
        } catch (IOException e) {
            throw new FileStorageException("Could not create storage directory " + root, e);
        }
        log.info("File storage: local filesystem at {}", root);
    }

    @Override
    public String type() {
        return "local";
    }

    @Override
    public void store(String key, InputStream content, long size, String contentType) {
        Path target = resolve(key);
        try {
            Files.createDirectories(target.getParent());
            Files.copy(content, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new FileStorageException("Could not store file " + key, e);
        }
    }

    @Override
    public Resource load(String key) {
        Path file = resolve(key);
        try {
            Resource resource = new UrlResource(file.toUri());
            if (resource.exists() && resource.isReadable()) {
                return resource;
            }
        } catch (MalformedURLException e) {
            throw new FileStorageException("File not found: " + key, e);
        }
        throw new FileStorageException("File not found or not readable: " + key);
    }

    @Override
    public void delete(String key) {
        try {
            Files.deleteIfExists(resolve(key));
        } catch (IOException e) {
            throw new FileStorageException("Could not delete file " + key, e);
        }
    }

    @Override
    public boolean exists(String key) {
        return Files.exists(resolve(key));
    }

    /** The key's path under the root; a key that escapes the root (e.g. {@code ../x}) is refused. */
    private Path resolve(String key) {
        Path path = root.resolve(key).normalize();
        if (!path.startsWith(root)) {
            throw new FileStorageException("Invalid storage key: " + key);
        }
        return path;
    }
}
