package com.wheelshiftpro.mapper;

import com.wheelshiftpro.utils.FileUrlBuilder;
import org.mapstruct.Named;

import java.util.List;

/**
 * File-id list ↔ TEXT column conversions for the {@code updateEntityFromRequest} mappers.
 *
 * <p>Mapped with {@code source = "...", qualifiedByName = "joinFileIds"} (not {@code expression = "java(...)"}),
 * so MapStruct applies the mapper's {@code NullValuePropertyMappingStrategy.IGNORE}: a list <b>left out</b> of a
 * PUT body keeps the stored ids, while an <b>explicit empty list</b> ({@code []}) clears them.
 */
public final class FileIdMappings {

    private FileIdMappings() {
    }

    @Named("joinFileIds")
    public static String joinFileIds(List<String> ids) {
        return FileUrlBuilder.joinList(ids);
    }
}
