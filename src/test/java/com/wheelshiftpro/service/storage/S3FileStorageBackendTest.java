package com.wheelshiftpro.service.storage;

import com.wheelshiftpro.exception.FileStorageException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("S3FileStorageBackend")
class S3FileStorageBackendTest {

    private final S3Client s3 = mock(S3Client.class);

    private S3FileStorageBackend backend() {
        return new S3FileStorageBackend(s3, "bucket-1", false);
    }

    @Test
    @DisplayName("store puts the object under the storage path with its content type")
    void store() {
        byte[] bytes = "pdf".getBytes(StandardCharsets.UTF_8);

        backend().store("documents/x.pdf", new ByteArrayInputStream(bytes), bytes.length, "application/pdf");

        ArgumentCaptor<PutObjectRequest> request = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3).putObject(request.capture(), any(RequestBody.class));
        assertThat(request.getValue().bucket()).isEqualTo("bucket-1");
        assertThat(request.getValue().key()).isEqualTo("documents/x.pdf");
        assertThat(request.getValue().contentType()).isEqualTo("application/pdf");
    }

    @Test
    @DisplayName("load streams the object with its length; a missing key is a FileStorageException")
    void load() throws Exception {
        byte[] bytes = "img".getBytes(StandardCharsets.UTF_8);
        when(s3.getObject(any(GetObjectRequest.class))).thenReturn(new ResponseInputStream<>(
                GetObjectResponse.builder().contentLength((long) bytes.length).build(),
                AbortableInputStream.create(new ByteArrayInputStream(bytes))));

        var resource = backend().load("images/a.jpg");

        assertThat(resource.contentLength()).isEqualTo(3);
        assertThat(resource.getFilename()).isEqualTo("a.jpg");
        assertThat(resource.getInputStream().readAllBytes()).isEqualTo(bytes);

        when(s3.getObject(any(GetObjectRequest.class))).thenThrow(NoSuchKeyException.builder().message("no").build());
        assertThatThrownBy(() -> backend().load("images/none.jpg")).isInstanceOf(FileStorageException.class);
    }

    @Test
    @DisplayName("delete removes the object; exists answers false for a missing key")
    void deleteAndExists() {
        backend().delete("images/a.jpg");
        verify(s3).deleteObject(any(DeleteObjectRequest.class));

        when(s3.headObject(any(HeadObjectRequest.class))).thenThrow(NoSuchKeyException.builder().message("no").build());
        assertThat(backend().exists("images/a.jpg")).isFalse();
    }

    @Test
    @DisplayName("startup fails fast: unreachable bucket, missing bucket/region, half-configured keys")
    void failFast() {
        when(s3.headBucket(any(HeadBucketRequest.class))).thenThrow(NoSuchBucketException.builder().message("x").build());
        assertThatThrownBy(() -> new S3FileStorageBackend(s3, "bucket-1", true))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("bucket-1");

        assertThatThrownBy(() -> S3FileStorageBackend.validate("", "ap-south-1", "", ""))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("bucket-name");
        assertThatThrownBy(() -> S3FileStorageBackend.validate("b", " ", "", ""))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("region");
        assertThatThrownBy(() -> S3FileStorageBackend.validate("b", "ap-south-1", "AKIA", ""))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("both");
        assertThatCode(() -> S3FileStorageBackend.validate("b", "ap-south-1", "", "")).doesNotThrowAnyException();
    }
}
