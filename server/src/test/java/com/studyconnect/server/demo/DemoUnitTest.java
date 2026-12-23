package com.studyconnect.server.demo;

import com.studyconnect.server.util.ServerConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class DemoUnitTest {
    @TempDir Path temp;
    @Test void catalogueHasEightyDifferentPostsAndTwentyFiveRealWorksheets() throws Exception {
        assertEquals(25, DemoContent.TOPICS.size());
        assertEquals(80, DemoContent.TOPICS.subList(0, 20).stream().flatMap(t -> t.posts().stream()).distinct().count());
        assertEquals(20, Arrays.stream(DemoContent.PEOPLE).map(p -> p[0]).distinct().count());
        for (int i = 0; i < 25; i++) {
            byte[] document = DemoContent.document(DemoContent.TOPICS.get(i), i);
            assertTrue(document.length > 1000);
            DemoAssets.validate(document, "text/plain");
        }
    }
    @Test void blocksPrivateAddressesUnsafeUrlsAndMalformedFiles() throws Exception {
        for (String address : List.of("127.0.0.1", "10.1.2.3", "169.254.169.254", "172.16.0.1", "192.168.1.1", "100.100.100.200", "::1", "fc00::1", "fe80::1"))
            assertFalse(DemoAssets.publicAddress(InetAddress.getByName(address)), address);
        assertTrue(DemoAssets.publicAddress(InetAddress.getByName("208.80.154.224")));
        for (String url : List.of("http://upload.wikimedia.org/test.png", "https://localhost/test", "https://upload.wikimedia.org.evil.example/x",
                "https://upload.wikimedia.org:8001/x", "https://user@upload.wikimedia.org/x"))
            assertThrows(IllegalArgumentException.class, () -> DemoAssets.validateUrl(URI.create(url)));
        assertThrows(Exception.class, () -> DemoAssets.validate(new byte[100], "image/png"));
        assertThrows(Exception.class, () -> DemoAssets.validate("MZ executable".getBytes(), "application/pdf"));
    }
    @Test void avatarsAreDifferentAndOpenableAndQuotaCannotExceed250Mb() throws Exception {
        Path file = temp.resolve("demo.properties"); Files.writeString(file, "assets.online=false\n");
        DemoConfig config = new DemoConfig(ServerConfig.current(), file, temp.resolve("demo"));
        DemoAssets assets = new DemoAssets(config);
        Set<String> hashes = new HashSet<>();
        for (int i = 0; i < 20; i++) {
            var avatar = assets.avatar(i); DemoAssets.validate(Files.readAllBytes(avatar.file()), avatar.mime());
            hashes.add(DemoAssets.sha(avatar.file()));
        }
        assertEquals(20, hashes.size());
        Files.writeString(file, "storage.mb=251\n");
        assertThrows(IllegalArgumentException.class, () -> new DemoConfig(ServerConfig.current(), file, temp));
    }
    @Test void fingerprintsIgnoreReadReceiptsButDetectContentChanges() throws Exception {
        var original = DemoSql.map("id", 1, "content", "Nội dung", "read_at", null, "updated_at", 1);
        var read = new LinkedHashMap<>(original); read.put("read_at", 2); read.put("updated_at", 2);
        assertEquals(DemoCleanup.fingerprint(original), DemoCleanup.fingerprint(read));
        read.put("content", "Đã sửa");
        assertNotEquals(DemoCleanup.fingerprint(original), DemoCleanup.fingerprint(read));
    }
    @Test void searchResultMustMatchTheLearningSubject() {
        var python = DemoContent.TOPICS.get(1);
        assertTrue(DemoAssets.matchesTopic(python, "File:Think Python.pdf - Python programming language", true));
        assertFalse(DemoAssets.matchesTopic(python, "Assessing operational resilience of electrical distribution systems", true));
        assertFalse(DemoAssets.matchesTopic(python, "Python snake photograph", true));
        assertTrue(DemoAssets.matchesTopic(DemoContent.TOPICS.get(24), "Arduino Uno R3 electronics board", false));
    }
}
