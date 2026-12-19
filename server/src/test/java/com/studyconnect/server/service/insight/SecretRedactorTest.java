package com.studyconnect.server.service.insight;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SecretRedactorTest {

    private static void assertHidden(String input, String secret) {
        String output = SecretRedactor.redact(input);
        assertFalse(output.contains(secret), () -> "Còn lộ bí mật: " + output);
        assertTrue(output.contains(SecretRedactor.MASK), () -> "Không có dấu che: " + output);
    }

    @Test
    void hidesPasswordsTokensAndKeys() {
        assertHidden("mật khẩu: Hunter2024!", "Hunter2024!");
        assertHidden("password=abc123xyz", "abc123xyz");
        assertHidden("Gửi bạn token: 'tok-9988-secret'", "tok-9988-secret");
        assertHidden("api_key=ABCD1234EFGH", "ABCD1234EFGH");
        assertHidden("Authorization: Bearer abcdefghij.klmnop", "abcdefghij.klmnop");
        assertHidden("jdbc:mysql://root:SuperSecret@10.0.0.2:3306/db", "SuperSecret");
        assertHidden("grant aig_ZXCVBNMasdfgh123", "aig_ZXCVBNMasdfgh123");
        assertHidden("khóa sk-abcdefghijklmnopqrstuvwx", "sk-abcdefghijklmnopqrstuvwx");
        assertHidden("ghp_abcdefghijklmnopqrstuvwxyz1234", "ghp_abcdefghijklmnopqrstuvwxyz1234");
        assertHidden("jwt eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTYifQ.abcdefghij", "eyJhbGciOiJIUzI1NiJ9");
        assertHidden("hash 0123456789abcdef0123456789abcdef01", "0123456789abcdef0123456789abcdef01");
        assertHidden("-----BEGIN PRIVATE KEY-----\nMIIEvQ\n-----END PRIVATE KEY-----", "MIIEvQ");
    }

    @Test
    void keepsOrdinaryStudyText() {
        String text = "Bài giảng Cấu trúc dữ liệu chương 3: cây nhị phân, mật độ 0.5, xem https://example.edu/bai-3";
        assertEquals(text, SecretRedactor.redact(text));
        assertNull(SecretRedactor.redact(null));
        assertEquals("", SecretRedactor.redact(""));
    }

    @Test
    void cleanStripsControlCharactersAndTruncates() {
        assertEquals("abc\ndef", SecretRedactor.clean("a\u0000bc\ndef\u0007", 100));
        assertEquals("abcde…", SecretRedactor.clean("abcdefghij", 5));
        assertNull(SecretRedactor.clean(null, 5));
    }
}
