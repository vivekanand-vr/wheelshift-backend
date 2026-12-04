package com.wheelshiftpro.mapper;

import com.wheelshiftpro.dto.response.FileMetadataResponse;
import com.wheelshiftpro.entity.FileMetadata;
import com.wheelshiftpro.utils.FileUrlBuilder;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.List;

/**
 * MapStruct mapper for FileMetadata entity.
 *
 * <p>{@code publicUrl} is generated per response as a signed, expiring URL (the value stored in
 * the database is a legacy unsigned path and is not exposed).
 */
@Mapper(componentModel = "spring", imports = FileUrlBuilder.class)
public interface FileMetadataMapper {

    @Mapping(target = "publicUrl", expression = "java(FileUrlBuilder.buildFileUrl(fileMetadata.getFileId()))")
    FileMetadataResponse toResponse(FileMetadata fileMetadata);

    @Mapping(target = "publicUrl", expression = "java(FileUrlBuilder.buildFileUrl(fileMetadata.getFileId()))")
    FileMetadataResponse.Simplified toSimplifiedResponse(FileMetadata fileMetadata);

    List<FileMetadataResponse> toResponseList(List<FileMetadata> fileMetadataList);

    List<FileMetadataResponse.Simplified> toSimplifiedResponseList(List<FileMetadata> fileMetadataList);
}
