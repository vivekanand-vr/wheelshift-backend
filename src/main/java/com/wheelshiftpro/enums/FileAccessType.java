package com.wheelshiftpro.enums;

/** What happened to a file (BL 15.1 / 15.3), as stored in {@code file_access_logs.access_type}. */
public enum FileAccessType {
    UPLOAD,
    /** Served inline (e.g. an image shown in the UI). */
    VIEW,
    /** Served as an attachment ({@code ?download=true}). */
    DOWNLOAD,
    DELETE
}
