package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.dto.response.meta.EnumValueResponse;
import com.wheelshiftpro.dto.response.meta.FileTypeInfoResponse;
import com.wheelshiftpro.enums.FileType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class MetaServiceImplTest {

    private final MetaServiceImpl service = new MetaServiceImpl();

    @Test
    @DisplayName("enums keyed by simple name, values in declaration order with labels")
    void enumsCatalog() {
        Map<String, List<EnumValueResponse>> enums = service.getEnums();

        assertThat(enums).containsKeys("CarStatus", "InquiryStatus", "TaskStatus", "RoleType",
                "NotificationEventType", "PaymentMethod", "ScopeType");
        assertThat(enums.get("CarStatus")).extracting(EnumValueResponse::getValue)
                .containsExactly("AVAILABLE", "RESERVED", "SOLD", "MAINTENANCE");
        assertThat(enums.get("TaskStatus")).contains(new EnumValueResponse("IN_PROGRESS", "In progress"));
    }

    @Test
    @DisplayName("labels: UPPER_SNAKE → Sentence case")
    void labels() {
        assertThat(MetaServiceImpl.label("STORE_MANAGER")).isEqualTo("Store manager");
        assertThat(MetaServiceImpl.label("CNG")).isEqualTo("Cng");
    }

    @Test
    @DisplayName("file types expose upload limits")
    void fileTypes() {
        List<FileTypeInfoResponse> types = service.getFileTypes();

        assertThat(types).hasSize(FileType.values().length);
        FileTypeInfoResponse image = types.stream().filter(t -> t.getType().equals("IMAGE")).findFirst().orElseThrow();
        assertThat(image.getMaxSizeBytes()).isEqualTo(FileType.IMAGE.getMaxSizeBytes());
        assertThat(image.getAllowedExtensions()).isNotEmpty();
    }
}
