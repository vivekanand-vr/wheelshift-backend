package com.wheelshiftpro.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileStorageTypeCheckTest {

    @Test
    @DisplayName("local and s3 are accepted; anything else fails startup")
    void types() {
        assertThatCode(() -> FileStorageTypeCheck.check("local")).doesNotThrowAnyException();
        assertThatCode(() -> FileStorageTypeCheck.check("s3")).doesNotThrowAnyException();
        assertThatThrownBy(() -> FileStorageTypeCheck.check("hybrid")).isInstanceOf(IllegalStateException.class);
    }
}
