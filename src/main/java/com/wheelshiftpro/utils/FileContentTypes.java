package com.wheelshiftpro.utils;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Server-side rules for what may be uploaded and how stored files are served.
 *
 * <p>Files are served from the API's own origin, including through unauthenticated signed URLs, so a file
 * the browser treats as a document (HTML, SVG, XML) would run its scripts with the API's origin (stored XSS).
 * Therefore:
 * <ul>
 *   <li>active-content types are refused on upload ({@link #isBlockedExtension}, {@link #isBlockedMimeType});</li>
 *   <li>the {@code Content-Type} of a download comes from this allow-list, keyed by the stored extension, never
 *       from the type the client declared; anything unknown is {@code application/octet-stream};</li>
 *   <li>only {@link #isInlineSafe inline-safe} types are ever shown inline; everything else is an attachment.</li>
 * </ul>
 */
public final class FileContentTypes {

    public static final String OCTET_STREAM = "application/octet-stream";

    /** Extensions a browser may render as an active document. Refused for every file type, OTHER included. */
    private static final Set<String> BLOCKED_EXTENSIONS = Set.of(
            "svg", "svgz", "html", "htm", "xhtml", "xht", "shtml", "mht", "mhtml",
            "xml", "xsl", "xslt", "js", "mjs", "swf", "hta");

    /**
     * Declared MIME types that mark active content (prefix match), plus any {@code ...+xml} type such as
     * {@code image/svg+xml}. Office types ({@code application/vnd.openxmlformats-...}) are not affected.
     */
    private static final Set<String> BLOCKED_MIME_PREFIXES = Set.of(
            "image/svg", "text/html", "application/xhtml", "text/xml", "application/xml", "text/xsl",
            "text/javascript", "application/javascript", "application/x-javascript", "text/ecmascript",
            "application/ecmascript", "application/x-shockwave-flash", "application/hta");

    private static final Map<String, String> CONTENT_TYPES = Map.ofEntries(
            Map.entry("jpg", "image/jpeg"),
            Map.entry("jpeg", "image/jpeg"),
            Map.entry("png", "image/png"),
            Map.entry("gif", "image/gif"),
            Map.entry("bmp", "image/bmp"),
            Map.entry("webp", "image/webp"),
            Map.entry("pdf", "application/pdf"),
            Map.entry("txt", "text/plain"),
            Map.entry("csv", "text/csv"),
            Map.entry("rtf", "application/rtf"),
            Map.entry("doc", "application/msword"),
            Map.entry("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
            Map.entry("odt", "application/vnd.oasis.opendocument.text"),
            Map.entry("xls", "application/vnd.ms-excel"),
            Map.entry("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
            Map.entry("xlsm", "application/vnd.ms-excel.sheet.macroEnabled.12"),
            Map.entry("xlsb", "application/vnd.ms-excel.sheet.binary.macroEnabled.12"));

    /** Types a browser displays passively; only these may be served with {@code Content-Disposition: inline}. */
    private static final Set<String> INLINE_SAFE_EXTENSIONS = Set.of("jpg", "jpeg", "png", "gif", "bmp", "webp", "pdf", "txt");

    private FileContentTypes() {
    }

    public static boolean isBlockedExtension(String extension) {
        return extension != null && BLOCKED_EXTENSIONS.contains(normalize(extension));
    }

    public static boolean isBlockedMimeType(String mimeType) {
        if (mimeType == null) {
            return false;
        }
        String normalized = mimeType.toLowerCase(Locale.ROOT).trim();
        int parameters = normalized.indexOf(';');
        String type = (parameters >= 0 ? normalized.substring(0, parameters) : normalized).trim();
        return type.endsWith("+xml") || BLOCKED_MIME_PREFIXES.stream().anyMatch(type::startsWith);
    }

    /** The {@code Content-Type} to serve a file with; {@value #OCTET_STREAM} for anything not on the allow-list. */
    public static String contentTypeFor(String extension) {
        return extension == null ? OCTET_STREAM : CONTENT_TYPES.getOrDefault(normalize(extension), OCTET_STREAM);
    }

    public static boolean isInlineSafe(String extension) {
        return extension != null && INLINE_SAFE_EXTENSIONS.contains(normalize(extension));
    }

    /** Extension of a file name, lower case, without the dot; empty when there is none. */
    public static String extensionOf(String filename) {
        if (filename == null) {
            return "";
        }
        int dot = filename.lastIndexOf('.');
        return dot < 0 || dot == filename.length() - 1 ? "" : normalize(filename.substring(dot + 1));
    }

    private static String normalize(String extension) {
        return extension.toLowerCase(Locale.ROOT).replaceFirst("^\\.", "");
    }
}
