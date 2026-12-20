package com.studyconnect.common.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Định dạng tệp Nexora AI đọc được. Đây là danh sách gốc: Client dùng cho hộp chọn tệp, Server dùng để kiểm tra
 * tệp tải lên, và {@code ai-document-extractor/formats.py} phải khớp (test Python đối chiếu với tệp này).
 *
 * <ul>
 *   <li>{@link #GROUP_OFFICE}: PDF và Office mới, đọc trực tiếp; trang PDF không có chữ thì OCR.</li>
 *   <li>{@link #GROUP_LEGACY_OFFICE}: Office cũ, đổi định dạng bằng LibreOffice headless trong thư mục tạm cô lập.</li>
 *   <li>{@link #GROUP_TEXT}, {@link #GROUP_CODE}: văn bản UTF-8; mã nguồn chỉ được đọc, không bao giờ chạy.</li>
 *   <li>{@link #GROUP_IMAGE}: OCR lấy chữ; nếu model có Vision thì gửi thêm ảnh để AI mô tả nội dung hình.</li>
 * </ul>
 */
public final class AiFormats {
    public static final String GROUP_OFFICE = "OFFICE";
    public static final String GROUP_LEGACY_OFFICE = "LEGACY_OFFICE";
    public static final String GROUP_TEXT = "TEXT";
    public static final String GROUP_IMAGE = "IMAGE";
    public static final String GROUP_CODE = "CODE";

    public record Format(String extension, String group, String mimeType) {
        public boolean image() {
            return GROUP_IMAGE.equals(group);
        }

        /** Tệp văn bản thuần: Server kiểm tra UTF-8 thay cho chữ ký nhị phân. */
        public boolean plainText() {
            return GROUP_TEXT.equals(group) || GROUP_CODE.equals(group);
        }
    }

    private static final Map<String, Format> FORMATS = new LinkedHashMap<>();

    static {
        add(GROUP_OFFICE, "pdf", "application/pdf");
        add(GROUP_OFFICE, "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        add(GROUP_OFFICE, "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        add(GROUP_OFFICE, "pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation");
        add(GROUP_LEGACY_OFFICE, "doc", "application/msword");
        add(GROUP_LEGACY_OFFICE, "xls", "application/vnd.ms-excel");
        add(GROUP_LEGACY_OFFICE, "ppt", "application/vnd.ms-powerpoint");
        add(GROUP_TEXT, "txt", "text/plain");
        add(GROUP_TEXT, "md", "text/markdown");
        add(GROUP_TEXT, "csv", "text/csv");
        add(GROUP_TEXT, "json", "application/json");
        add(GROUP_TEXT, "xml", "application/xml");
        add(GROUP_TEXT, "html", "text/html");
        add(GROUP_TEXT, "yaml", "application/yaml");
        add(GROUP_TEXT, "yml", "application/yaml");
        add(GROUP_TEXT, "tex", "application/x-tex");
        add(GROUP_IMAGE, "jpg", "image/jpeg");
        add(GROUP_IMAGE, "jpeg", "image/jpeg");
        add(GROUP_IMAGE, "png", "image/png");
        add(GROUP_IMAGE, "webp", "image/webp");
        add(GROUP_IMAGE, "bmp", "image/bmp");
        add(GROUP_IMAGE, "tiff", "image/tiff");
        add(GROUP_IMAGE, "tif", "image/tiff");
        for (String code : List.of("java", "py", "c", "cpp", "h", "hpp", "js", "ts", "sql", "css", "sh", "ps1",
                "php", "go", "rs", "kt")) {
            add(GROUP_CODE, code, "text/plain");
        }
    }

    private AiFormats() {
    }

    private static void add(String group, String extension, String mimeType) {
        FORMATS.put(extension, new Format(extension, group, mimeType));
    }

    public static Optional<Format> forExtension(String extension) {
        if (extension == null) return Optional.empty();
        return Optional.ofNullable(FORMATS.get(extension.trim().toLowerCase(Locale.ROOT)));
    }

    public static Optional<Format> forFileName(String fileName) {
        if (fileName == null) return Optional.empty();
        String name = fileName.trim();
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) return Optional.empty();
        return forExtension(name.substring(dot + 1));
    }

    public static boolean isImage(String fileName) {
        return forFileName(fileName).map(Format::image).orElse(false);
    }

    public static List<String> extensions() {
        return Collections.unmodifiableList(new ArrayList<>(FORMATS.keySet()));
    }

    public static List<String> extensions(String group) {
        List<String> result = new ArrayList<>();
        for (Format format : FORMATS.values()) {
            if (format.group().equals(group)) result.add(format.extension());
        }
        return result;
    }

    public static List<String> groups() {
        return List.of(GROUP_OFFICE, GROUP_LEGACY_OFFICE, GROUP_TEXT, GROUP_IMAGE, GROUP_CODE);
    }

    public static String groupLabel(String group) {
        return switch (group) {
            case GROUP_OFFICE -> "PDF, Word, Excel, PowerPoint";
            case GROUP_LEGACY_OFFICE -> "Office cũ (DOC, XLS, PPT)";
            case GROUP_TEXT -> "Văn bản và dữ liệu";
            case GROUP_IMAGE -> "Hình ảnh";
            case GROUP_CODE -> "Mã nguồn";
            default -> group;
        };
    }
}
