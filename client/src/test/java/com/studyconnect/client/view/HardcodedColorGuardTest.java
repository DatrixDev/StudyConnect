package com.studyconnect.client.view;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Spec §36: màu lấy từ design token chung, không viết cứng trong View. Ngoại lệ có chủ đích phải ghi chú
 * {@code // token-exempt: lý do} trên cùng dòng.
 */
class HardcodedColorGuardTest {
    private static final Path SOURCES = Path.of("src", "main", "java");
    private static final Set<String> THEME_CLASSES = Set.of("MainTheme.java", "AuthTheme.java");
    private static final Pattern NEW_COLOR = Pattern.compile("new\\s+(java\\.awt\\.)?Color\\s*\\(");
    private static final Pattern NAMED_COLOR = Pattern.compile(
            "\\bColor\\.(WHITE|BLACK|RED|GREEN|BLUE|GRAY|LIGHT_GRAY|DARK_GRAY|ORANGE|YELLOW|PINK|MAGENTA|CYAN"
                    + "|white|black|red|green|blue|gray|lightGray|darkGray|orange|yellow|pink|magenta|cyan)\\b");
    private static final Pattern HTML_HEX = Pattern.compile("color\\s*[:=]\\s*['\"]?#[0-9a-fA-F]{6}");

    @Test
    void viewsUseDesignTokensInsteadOfHardcodedColors() throws IOException {
        List<String> violations = new ArrayList<>();
        try (Stream<Path> files = Files.walk(SOURCES)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                if (THEME_CLASSES.contains(file.getFileName().toString())) continue;
                List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
                for (int index = 0; index < lines.size(); index++) {
                    String line = lines.get(index);
                    if (line.contains("token-exempt:")) continue;
                    String code = line.strip();
                    if (code.startsWith("//") || code.startsWith("*")) continue;
                    if (NEW_COLOR.matcher(line).find() || NAMED_COLOR.matcher(line).find()
                            || HTML_HEX.matcher(line).find()) {
                        violations.add(SOURCES.relativize(file) + ":" + (index + 1) + ": " + code);
                    }
                }
            }
        }
        assertTrue(violations.isEmpty(), "Màu viết cứng (dùng MainTheme/ServerTheme hoặc DesignTokens):\n"
                + String.join("\n", violations));
    }
}
