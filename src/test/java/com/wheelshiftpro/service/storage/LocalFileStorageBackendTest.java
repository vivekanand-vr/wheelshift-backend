package com.wheelshiftpro.service.storage;

import com.wheelshiftpro.exception.FileStorageException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("LocalFileStorageBackend")
class LocalFileStorageBackendTest {

    @TempDir
    Path root;

    private LocalFileStorageBackend backend() {
        return new LocalFileStorageBackend(root.toString());
    }

    @Test
    @DisplayName("store, load, exists and delete under the base path")
    void roundTrip() throws Exception {
        LocalFileStorageBackend backend = backend();
        byte[] bytes = "hello".getBytes(StandardCharsets.UTF_8);

        backend.store("images/a.jpg", new ByteArrayInputStream(bytes), bytes.length, "image/jpeg");

        assertThat(Files.readAllBytes(root.resolve("images/a.jpg"))).isEqualTo(bytes);
        assertThat(backend.exists("images/a.jpg")).isTrue();
        assertThat(backend.load("images/a.jpg").getContentAsByteArray()).isEqualTo(bytes);

        backend.delete("images/a.jpg");
        assertThat(backend.exists("images/a.jpg")).isFalse();
        backend.delete("images/a.jpg"); // deleting a missing key is fine
    }

    @Test
    @DisplayName("loading a missing file fails with FileStorageException")
    void missing() {
        assertThatThrownBy(() -> backend().load("images/none.jpg")).isInstanceOf(FileStorageException.class);
    }

    @Test
    @DisplayName("a key that escapes the base path is refused")
    void traversal() {
        assertThatThrownBy(() -> backend().store("../evil.txt", new ByteArrayInputStream(new byte[0]), 0, "text/plain"))
                .isInstanceOf(FileStorageException.class);
    }
}
