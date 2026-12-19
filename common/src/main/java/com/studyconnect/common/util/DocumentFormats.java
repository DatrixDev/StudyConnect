package com.studyconnect.common.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;


public final class DocumentFormats {
    public static final String KIND_PDF = "PDF";
    public static final String KIND_WORD = "WORD";
    public static final String KIND_SLIDE = "SLIDE";
    public static final String KIND_SHEET = "SHEET";
    public static final String KIND_TEXT = "TEXT";
    public static final String KIND_IMAGE = "IMAGE";


    public static final String PREVIEW_IMAGE = "IMAGE";

    public static final String PREVIEW_TEXT = "TEXT";

    public static final String PREVIEW_OFFICE_TEXT = "OFFICE_TEXT";

    public static final String PREVIEW_NONE = "NONE";

    public static final int MAX_TITLE_LENGTH = 200;
    public static final int MAX_DESCRIPTION_LENGTH = 2000;
    public static final int MAX_SUBJECT_LENGTH = 100;
    public static final int MAX_FILE_NAME_LENGTH = 255;
    public static final long MAX_IMAGE_PREVIEW_BYTES = 10L * 1024 * 1024;
    public static final int MAX_TEXT_PREVIEW_BYTES = 256 * 1024;

    private static final Set<String> RESERVED_NAMES = Set.of("CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9");

    public record Format(String extension, String kind, String mimeType, String preview) {
        public boolean previewable() {
            return !PREVIEW_NONE.equals(preview);
        }
    }

    private static final Map<String, Format> FORMATS = new LinkedHashMap<>();

    static {
        add("pdf", KIND_PDF, "application/pdf", PREVIEW_NONE);
        add("doc", KIND_WORD, "application/msword", PREVIEW_NONE);
        add("docx", KIND_WORD, "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                PREVIEW_OFFICE_TEXT);
        add("ppt", KIND_SLIDE, "application/vnd.ms-powerpoint", PREVIEW_NONE);
        add("pptx", KIND_SLIDE, "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                PREVIEW_OFFICE_TEXT);
        add("xls", KIND_SHEET, "application/vnd.ms-excel", PREVIEW_NONE);
        add("xlsx", KIND_SHEET, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", PREVIEW_NONE);
        add("csv", KIND_SHEET, "text/csv", PREVIEW_TEXT);
        add("txt", KIND_TEXT, "text/plain", PREVIEW_TEXT);
        add("md", KIND_TEXT, "text/markdown", PREVIEW_TEXT);
        add("png", KIND_IMAGE, "image/png", PREVIEW_IMAGE);
        add("jpg", KIND_IMAGE, "image/jpeg", PREVIEW_IMAGE);
        add("jpeg", KIND_IMAGE, "image/jpeg", PREVIEW_IMAGE);
        add("gif", KIND_IMAGE, "image/gif", PREVIEW_IMAGE);
    }

    private DocumentFormats() {
    }

    private static void add(String extension, String kind, String mimeType, String preview) {
        FORMATS.put(extension, new Format(extension, kind, mimeType, preview));
    }

    public static Optional<Format> forExtension(String extension) {
        if (extension == null) return Optional.empty();
        return Optional.ofNullable(FORMATS.get(extension.toLowerCase(Locale.ROOT)));
    }

    public static Optional<Format> forFileName(String fileName) {
        return forExtension(extensionOf(fileName));
    }


    public static String extensionOf(String fileName) {
        if (fileName == null) return "";
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) return "";
        return fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    public static List<String> extensions() {
        return Collections.unmodifiableList(new ArrayList<>(FORMATS.keySet()));
    }

    public static List<String> previewExtensions() {
        List<String> values = new ArrayList<>();
        for (Format format : FORMATS.values()) if (format.previewable()) values.add(format.extension());
        return values;
    }

    public static List<String> kinds() {
        return List.of(KIND_PDF, KIND_WORD, KIND_SLIDE, KIND_SHEET, KIND_TEXT, KIND_IMAGE);
    }

    public static boolean isKind(String kind) {
        return kind != null && kinds().contains(kind);
    }

    public static String kindLabel(String kind) {
        if (kind == null) return "Khác";
        return switch (kind) {
            case KIND_PDF -> "PDF";
            case KIND_WORD -> "Word";
            case KIND_SLIDE -> "Trình chiếu";
            case KIND_SHEET -> "Bảng tính";
            case KIND_TEXT -> "Văn bản";
            case KIND_IMAGE -> "Hình ảnh";
            default -> kind;
        };
    }


    public static String sanitizeFileName(String raw) {
        if (raw == null) throw new IllegalArgumentException("Tên tệp không hợp lệ");
        String name = raw.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) name = name.substring(slash + 1);
        StringBuilder clean = new StringBuilder(name.length());
        for (int index = 0; index < name.length(); index++) {
            char value = name.charAt(index);
            if (Character.isISOControl(value) || "<>:\"|?*".indexOf(value) >= 0) continue;
            clean.append(value);
        }
        name = clean.toString().strip();
        while (name.endsWith(".") || name.endsWith(" ")) name = name.substring(0, name.length() - 1);
        if (name.isEmpty() || name.equals(".") || name.equals("..") || name.startsWith(".")) {
            throw new IllegalArgumentException("Tên tệp không hợp lệ");
        }
        if (name.length() > MAX_FILE_NAME_LENGTH) {
            throw new IllegalArgumentException("Tên tệp dài quá " + MAX_FILE_NAME_LENGTH + " ký tự");
        }
        String base = name.contains(".") ? name.substring(0, name.indexOf('.')) : name;
        if (RESERVED_NAMES.contains(base.toUpperCase(Locale.ROOT))) {
            throw new IllegalArgumentException("Tên tệp không hợp lệ: " + name);
        }
        if (forFileName(name).isEmpty()) {
            String extension = extensionOf(name);
            throw new IllegalArgumentException(extension.isEmpty() ? "Tệp không có phần mở rộng"
                    : "Định dạng ." + extension + " không được hỗ trợ. Chấp nhận: " + String.join(", ", extensions()));
        }
        return name;
    }

    public static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024L * 1024) return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024));
        return String.format(Locale.ROOT, "%.2f GB", bytes / (1024.0 * 1024 * 1024));
    }
}
