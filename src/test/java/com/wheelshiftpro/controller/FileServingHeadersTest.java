package com.wheelshiftpro.controller;

import com.wheelshiftpro.dto.response.FileMetadataResponse;
import com.wheelshiftpro.service.FileStorageService;
import com.wheelshiftpro.utils.FileContentTypes;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Response headers of file downloads (issue 004): server-chosen content type, inline only for passive types,
 * a restrictive CSP, and a correctly encoded file name.
 */
class FileServingHeadersTest {

    private final FileStorageService service = mock(FileStorageService.class);
    private final FileStorageController controller = new FileStorageController(service);

    private ResponseEntity<Resource> download(String originalName, String extension, String storedMime, boolean force) {
        when(service.getFileAsResource("f1")).thenReturn(new ByteArrayResource(new byte[]{1}));
        when(service.getFileMetadata("f1")).thenReturn(FileMetadataResponse.builder()
                .fileId("f1").originalFilename(originalName).fileExtension(extension).mimeType(storedMime).build());
        return controller.downloadFile("f1", force);
    }

    @Test
    @DisplayName("an SVG stored before SVG was refused is served as an opaque attachment, never inline")
    void legacySvgIsAttachment() {
        ResponseEntity<Resource> response = download("logo.svg", "svg", "image/svg+xml", false);

        assertThat(response.getHeaders().getContentType()).hasToString("application/octet-stream");
        assertThat(response.getHeaders().getContentDisposition().isAttachment()).isTrue();
        assertThat(response.getHeaders().getFirst("Content-Security-Policy")).contains("sandbox", "default-src 'none'");
        assertThat(response.getHeaders().getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
    }

    @Test
    @DisplayName("images are inline with their real type, whatever MIME the client declared at upload")
    void imageInline() {
        ResponseEntity<Resource> response = download("car.jpg", "jpg", "text/html", false);

        assertThat(response.getHeaders().getContentType()).hasToString("image/jpeg");
        assertThat(response.getHeaders().getContentDisposition().isInline()).isTrue();
    }

    @Test
    @DisplayName("download=true forces an attachment; PDFs get a CSP without sandbox so viewers still work")
    void forcedDownloadAndPdf() {
        assertThat(download("car.jpg", "jpg", "image/jpeg", true).getHeaders().getContentDisposition().isAttachment())
                .isTrue();

        ResponseEntity<Resource> pdf = download("contract.pdf", "pdf", "application/pdf", false);
        assertThat(pdf.getHeaders().getContentType()).hasToString("application/pdf");
        assertThat(pdf.getHeaders().getFirst("Content-Security-Policy")).doesNotContain("sandbox");
    }

    @Test
    @DisplayName("a file stored without a MIME type is served as application/octet-stream instead of failing")
    void nullStoredMime() {
        ResponseEntity<Resource> response = download("data.bin", "bin", null, false);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getHeaders().getContentType()).hasToString("application/octet-stream");
    }

    @Test
    @DisplayName("quotes and non-ASCII characters in the file name produce a valid RFC 6266 header")
    void fileNameEncoding() {
        ContentDisposition disposition = FileStorageController.contentDisposition(false, "Ström \"final\".pdf", "f1");
        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(disposition);

        String header = headers.getFirst(HttpHeaders.CONTENT_DISPOSITION);
        assertThat(header).startsWith("attachment;").contains("filename*=UTF-8''");
        assertThat(ContentDisposition.parse(header).getFilename()).isEqualTo("Ström \"final\".pdf");
        assertThat(FileStorageController.contentDisposition(true, null, "f1").getFilename()).isEqualTo("f1");
    }

    @Test
    @DisplayName("FileContentTypes: blocked types, allow-list and inline-safe types")
    void contentTypeRules() {
        assertThat(FileContentTypes.isBlockedExtension("SVG")).isTrue();
        assertThat(FileContentTypes.isBlockedExtension(".html")).isTrue();
        assertThat(FileContentTypes.isBlockedExtension("png")).isFalse();
        assertThat(FileContentTypes.isBlockedMimeType("image/svg+xml; charset=utf-8")).isTrue();
        assertThat(FileContentTypes.isBlockedMimeType("application/rss+xml")).isTrue();
        assertThat(FileContentTypes.isBlockedMimeType("text/html")).isTrue();
        assertThat(FileContentTypes.isBlockedMimeType(
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")).isFalse();
        assertThat(FileContentTypes.contentTypeFor("PNG")).isEqualTo("image/png");
        assertThat(FileContentTypes.contentTypeFor("exe")).isEqualTo(FileContentTypes.OCTET_STREAM);
        assertThat(FileContentTypes.contentTypeFor(null)).isEqualTo(FileContentTypes.OCTET_STREAM);
        assertThat(FileContentTypes.isInlineSafe("pdf")).isTrue();
        assertThat(FileContentTypes.isInlineSafe("csv")).isFalse();
        assertThat(FileContentTypes.extensionOf("archive.TAR.GZ")).isEqualTo("gz");
        assertThat(FileContentTypes.extensionOf("noext")).isEmpty();
    }
}
