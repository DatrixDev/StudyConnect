package com.studyconnect.server.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ServerConfigTest {
    @Test
    void defaultsAreValidWithoutConfigFile() {
        ServerConfig config = ServerConfig.load();
        assertDoesNotThrow(config::validate);
        assertEquals(50001, config.getVideoUdpPort());
        assertEquals("0.0.0.0", config.getBindHost());
    }

    @Test
    void validationRejectsConflictingPortsAndBadValues() {
        ServerConfig config = ServerConfig.load().copy();
        config.set("server.file.port", config.getTcpPort());
        assertThrows(IllegalArgumentException.class, config::validate);

        ServerConfig udp = ServerConfig.load().copy();
        udp.set("server.video.udp.port", udp.getAudioUdpPort());
        assertThrows(IllegalArgumentException.class, udp::validate);

        ServerConfig text = ServerConfig.load().copy();
        text.set("server.tcp.max.clients", "nhiều");
        assertThrows(IllegalArgumentException.class, text::validate);

        ServerConfig database = ServerConfig.load().copy();
        database.set("db.url", "jdbc:sqlite:test.db");
        assertThrows(IllegalArgumentException.class, database::validate);
    }

    @Test
    void copyIsIndependentAndBlankPasswordKeepsStoredValue() {
        ServerConfig original = ServerConfig.load();
        ServerConfig copy = original.copy();
        copy.set("server.tcp.port", 3000);
        assertNotEquals(3000, original.getTcpPort());

        copy.setDbPassword("bi-mat".toCharArray(), false);
        assertTrue(copy.hasStoredDbPassword());
        copy.setDbPassword(new char[0], false);
        assertTrue(copy.hasStoredDbPassword());
        copy.setDbPassword(null, true);
        assertFalse(copy.hasStoredDbPassword());
    }
}
