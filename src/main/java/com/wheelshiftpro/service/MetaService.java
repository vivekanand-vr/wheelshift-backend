package com.wheelshiftpro.service;

import com.wheelshiftpro.dto.response.meta.EnumValueResponse;
import com.wheelshiftpro.dto.response.meta.FileTypeInfoResponse;

import java.util.List;
import java.util.Map;

/**
 * Static reference data for clients (enum values, upload rules).
 */
public interface MetaService {

    /**
     * @return every user-facing enum keyed by its simple class name (e.g. {@code CarStatus}),
     *         values in declaration order
     */
    Map<String, List<EnumValueResponse>> getEnums();

    /** @return upload rules per {@code FileType} */
    List<FileTypeInfoResponse> getFileTypes();
}
