package com.studyconnect.server.demo;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class DemoContent {
    record Topic(String subject, String query, List<String> posts, String note, String exercise, String answer) { }
    static final List<Topic> TOPICS = load();
    static final String[][] PEOPLE = {
        {"minh_java", "Nguyễn Quang Minh", "Lập trình Java và chia sẻ tài liệu"},
        {"linh_ngonngu", "Trần Khánh Linh", "Ngoại ngữ, học cùng nhau mỗi tối"},
        {"huy_robot", "Lê Đức Huy", "Robot dò line và điện tử"},
        {"an_python", "Phạm Gia An", "Python, dữ liệu và kiểm thử"},
        {"thao_hoibai", "Võ Phương Thảo", "Hỏi bài và ghi chú trên lớp"},
        {"khoa_socket", "Đặng Minh Khoa", "Socket và lập trình hệ thống"},
        {"ngoc_sach", "Bùi Bảo Ngọc", "Chia sẻ tài liệu học tập"},
        {"nam_cpp", "Hoàng Thành Nam", "C++, giải thuật"},
        {"mai_nhatngu", "Đỗ Ngọc Mai", "Tiếng Nhật N4"},
        {"phuc_iot", "Hồ Hữu Phúc", "IoT, ESP32 và cảm biến"},
        {"trang_notes", "Ngô Huyền Trang", "Ghi chú ôn thi"},
        {"bao_linux", "Dương Quốc Bảo", "Linux và mạng máy tính"},
        {"vy_testing", "Lý Tường Vy", "Kiểm thử phần mềm"},
        {"tuan_sql", "Nguyễn Anh Tuấn", "SQL và thiết kế cơ sở dữ liệu"},
        {"ha_graphics", "Trần Thu Hà", "Đồ họa máy tính"},
        {"son_ml", "Lê Hoàng Sơn", "Machine Learning cơ bản"},
        {"yen_english", "Phạm Hải Yến", "Luyện đọc tiếng Anh"},
        {"dat_docker", "Võ Tiến Đạt", "Docker và CI/CD"},
        {"quynh_tuongtac", "Đặng Như Quỳnh", "Ít đăng bài, thích đọc và trao đổi"},
        {"long_doan", "Bùi Nhật Long", "Đồ án và hoạt động sinh viên"}
    };
    static final String[] GROUPS = {"Cộng đồng Java Developer", "Ôn thi Đồ họa máy tính",
            "Lập trình hệ thống", "IoT và Robotics", "Japanese N4 Study"};
    static final int[] GROUP_TOPICS = {0, 6, 7, 10, 12};
    static final List<String> DIALOGUE = List.of("Mai nhóm mình bảo vệ đồ án lúc mấy giờ?",
            "8h sáng, tối nay mình còn sửa phần demo.", "Mình kiểm tra lại slide với các ca kiểm thử nhé.",
            "Nhớ ghi cả trường hợp mất kết nối nữa nha.", "Ừ, mình đã bổ sung cách khôi phục phiên.",
            "Tốt rồi. 7h30 gặp ở phòng thực hành nhé.", "Mình mang laptop và dây HDMI.", "Hẹn gặp mọi người sáng mai!");
    static String comment(Topic topic, int i) {
        return switch (i % 6) {
            case 0 -> topic.note();
            case 1 -> "Mình đang ôn phần " + topic.subject() + ". Bài luyện này có thể tự kiểm tra kết quả không?";
            case 2 -> topic.answer();
            case 3 -> "Thử bài này nhé: " + topic.exercise();
            case 4 -> "Cảm ơn bạn, mình sẽ ghi lại phần " + topic.subject() + " để ôn trước buổi thực hành.";
            default -> "Mình học cùng phần này, tối nay trao đổi thêm nhé.";
        };
    }
    static byte[] document(Topic topic, int index) {
        String text = "STUDYCONNECT — TÀI LIỆU HỌC TẬP MÔ PHỎNG\n" + topic.subject()
                + "\nTài liệu nguyên bản chuẩn bị sẵn, không sinh bằng AI. CC BY 4.0.\n\n"
                + "1. Mục tiêu\nNắm khái niệm cốt lõi và tự kiểm tra kết quả trước khi làm đồ án.\n\n"
                + "2. Kiến thức\n" + topic.note() + "\n\n3. Bài luyện\n" + topic.exercise()
                + "\n\n4. Gợi ý kiểm tra\n" + topic.answer()
                + "\nHãy viết đầu vào, đầu ra mong đợi, thử ca biên và ghi nhận kết quả."
                + "\n\n5. Thảo luận\n" + String.join("\n\n", topic.posts())
                + "\n\n6. Phiếu tự học " + (index + 1) + "\n"
                + "[ ] Giải thích khái niệm bằng lời của mình.\n[ ] Hoàn thành bài luyện không chép đáp án.\n"
                + "[ ] Thử một ví dụ sai và giải thích vì sao sai.\n[ ] Tổng hợp câu hỏi để thảo luận trong nhóm.\n"
                + "\nNguồn: bộ nội dung nguyên bản StudyConnect demo. Không phải giáo trình chính thức.\n";
        return text.getBytes(StandardCharsets.UTF_8);
    }
    private static List<Topic> load() {
        try (var input = DemoContent.class.getResourceAsStream("/demo/topics.tsv")) {
            if (input == null) throw new IOException("Thiếu nội dung demo");
            List<Topic> result = new ArrayList<>();
            try (var reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
                for (String line; (line = reader.readLine()) != null;) {
                    if (line.isBlank()) continue;
                    String[] fields = line.split("\t", -1);
                    if (fields.length != 9) throw new IOException("Nội dung demo cần 9 trường");
                    result.add(new Topic(fields[0], fields[1], List.of(fields[2], fields[3], fields[4], fields[5]),
                            fields[6], fields[7], fields[8]));
                }
            }
            return List.copyOf(result);
        } catch (IOException e) { throw new IllegalStateException(e); }
    }
}
