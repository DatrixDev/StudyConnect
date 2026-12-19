package com.studyconnect.server.backup;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SqlScriptReaderTest {

    private static List<String> split(String sql) throws IOException {
        List<String> statements = new ArrayList<>();
        try (SqlScriptReader reader = new SqlScriptReader(new StringReader(sql))) {
            String next;
            while ((next = reader.next()) != null) statements.add(next);
        }
        return statements;
    }

    @Test
    void splitsOnDelimiterOutsideQuotesAndDropsComments() throws IOException {
        List<String> statements = split("""
                -- chú thích đầu tệp
                SET time_zone = '+00:00';
                # chú thích kiểu MySQL
                INSERT INTO `t` (`a`, `b`) VALUES ('x;y', 'it\\'s; ok'),
                ('dòng\\nmới', "nháy ""kép"";");
                /* khối chú thích ; */ CREATE TABLE `c;d` (`id` INT);
                SELECT 5--1;
                """);
        assertEquals(4, statements.size(), statements.toString());
        assertEquals("SET time_zone = '+00:00'", statements.get(0));
        assertTrue(statements.get(1).startsWith("INSERT INTO `t`"));
        assertTrue(statements.get(1).endsWith("\"nháy \"\"kép\"\";\")"));
        assertEquals("CREATE TABLE `c;d` (`id` INT)", statements.get(2));
        assertEquals("SELECT 5--1", statements.get(3), "-- không theo sau khoảng trắng thì không phải chú thích");
    }

    @Test
    void handlesDelimiterDirectiveForTriggers() throws IOException {
        List<String> statements = split("""
                CREATE TABLE `a` (`id` INT);
                DELIMITER ;;
                CREATE TRIGGER `trg` BEFORE UPDATE ON `a` FOR EACH ROW BEGIN
                  SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'chỉ ghi thêm; không sửa';
                END;;
                DELIMITER ;
                INSERT INTO `a` (`id`) VALUES (1);
                """);
        assertEquals(3, statements.size(), statements.toString());
        assertTrue(statements.get(1).startsWith("CREATE TRIGGER `trg`"));
        assertTrue(statements.get(1).contains("'chỉ ghi thêm; không sửa';\nEND"));
        assertEquals("INSERT INTO `a` (`id`) VALUES (1)", statements.get(2));
    }

    @Test
    void keepsConditionalCommentsAndReportsUnterminatedString() throws IOException {
        List<String> statements = split("/*!40101 SET NAMES utf8mb4 */;\nSELECT 1");
        assertEquals(List.of("/*!40101 SET NAMES utf8mb4 */", "SELECT 1"), statements);
        assertThrows(IOException.class, () -> split("INSERT INTO `t` (`a`) VALUES ('chưa đóng);"));
    }

    @Test
    void restorerAcceptsOnlyBackupStatements() {
        assertDoesNotThrow(() -> MySqlRestorer.requireAllowed("SET FOREIGN_KEY_CHECKS = 0"));
        assertDoesNotThrow(() -> MySqlRestorer.requireAllowed("SET SQL_MODE = 'NO_AUTO_VALUE_ON_ZERO'"));
        assertDoesNotThrow(() -> MySqlRestorer.requireAllowed("DROP TABLE IF EXISTS `users`"));
        assertDoesNotThrow(() -> MySqlRestorer.requireAllowed("CREATE TABLE `users` (`id` BIGINT)"));
        assertDoesNotThrow(() -> MySqlRestorer.requireAllowed(
                "INSERT INTO `posts` (`id`, `body`, `data`, `n`) VALUES (1,'SELECT * INTO OUTFILE \\'/tmp/x\\'; GRANT',"
                        + "X'00FF',NULL),\n(2,'a',X'',-1.5e3)"),
                "nội dung chuỗi có chữ nguy hiểm vẫn khôi phục được");
        assertDoesNotThrow(() -> MySqlRestorer.requireAllowed(
                "CREATE TRIGGER `t` BEFORE DELETE ON `a` FOR EACH ROW BEGIN SIGNAL SQLSTATE '45000'; END"));

        assertThrows(SQLException.class, () -> MySqlRestorer.requireAllowed("GRANT ALL ON *.* TO 'x'@'%'"));
        assertThrows(SQLException.class, () -> MySqlRestorer.requireAllowed("DROP DATABASE studyconnect"));
        assertThrows(SQLException.class, () -> MySqlRestorer.requireAllowed("SET GLOBAL local_infile = 1"));
        assertThrows(SQLException.class, () -> MySqlRestorer.requireAllowed(
                "INSERT INTO `t` (`a`) VALUES ((SELECT password_hash FROM users LIMIT 1))"),
                "INSERT chỉ được chứa giá trị hằng");
        assertThrows(SQLException.class, () -> MySqlRestorer.requireAllowed(
                "INSERT INTO `t` (`a`) VALUES (LOAD_FILE('/etc/passwd'))"));
        assertThrows(SQLException.class, () -> MySqlRestorer.requireAllowed(
                "CREATE TABLE `x` AS SELECT 1 INTO OUTFILE '/tmp/a'"));
        assertThrows(SQLException.class, () -> MySqlRestorer.requireAllowed("SELECT * FROM users"));
    }

    @Test
    void stripsDefinerFromTriggersAndViews() {
        assertEquals("CREATE TRIGGER `t` BEFORE UPDATE ON `a` FOR EACH ROW SET @x = 1",
                MySqlDumper.stripDefiner("CREATE DEFINER=`root`@`%` TRIGGER `t` BEFORE UPDATE ON `a` FOR EACH ROW SET @x = 1"));
        assertEquals("CREATE ALGORITHM=UNDEFINED SQL SECURITY DEFINER VIEW `v` AS select 1",
                MySqlDumper.stripDefiner("CREATE ALGORITHM=UNDEFINED DEFINER=`app`@`localhost` SQL SECURITY DEFINER VIEW `v` AS select 1"));
    }

    @Test
    void escapesStringsLikeMysqldump() {
        StringBuilder target = new StringBuilder();
        MySqlDumper.appendString(target, "a'b\\c\nd\re\0f\u001Ag 😀");
        assertEquals("'a\\'b\\\\c\\nd\\re\\0f\\Zg 😀'", target.toString());
    }
}
