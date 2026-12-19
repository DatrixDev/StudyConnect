package com.studyconnect.server.service.ai;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.ConnectException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiHealthMonitorTest {
    @Test
    void reportsOnlyWhatWasMeasured() {
        AiSettings settings = new AiSettings("http://n8n.test/webhook/chat", "", "http://n8n.test/healthz",
                "http://ollama.test/", "http://qdrant.test", "qdrant-key", "", "qwen3.5:9b", true,
                Duration.ofSeconds(5), Duration.ofSeconds(5), 1, 5, Duration.ofSeconds(30), 2, 8, 2, 200, 10, 8000,
                Duration.ofSeconds(30), 25, "", "");
        List<String> calls = new ArrayList<>();
        AiHealthMonitor.Probe probe = new AiHealthMonitor.Probe() {
            @Override
            public AiHealthMonitor.ProbeResponse get(String url, Map<String, String> headers, Duration timeout)
                    throws IOException {
                calls.add("GET " + url + " " + headers);
                if (url.startsWith("http://n8n.test")) throw new ConnectException("refused");
                if (url.startsWith("http://qdrant.test")) return new AiHealthMonitor.ProbeResponse(200, "ok");
                return new AiHealthMonitor.ProbeResponse(200, "{\"version\":\"0.12\"}");
            }

            @Override
            public AiHealthMonitor.ProbeResponse post(String url, String json, Duration timeout) {
                calls.add("POST " + url + " " + json);
                return new AiHealthMonitor.ProbeResponse(200, "{\"capabilities\":[\"completion\",\"tools\"]}");
            }
        };
        AiHealthMonitor monitor = new AiHealthMonitor(settings, probe, System::currentTimeMillis);
        assertNull(monitor.statuses().get(AiHealthMonitor.Service.OLLAMA).up(), "Chưa kiểm tra thì chưa biết");
        monitor.checkNow();

        Map<AiHealthMonitor.Service, AiHealthMonitor.Status> statuses = monitor.statuses();
        assertEquals(Boolean.FALSE, statuses.get(AiHealthMonitor.Service.N8N).up());
        assertTrue(statuses.get(AiHealthMonitor.Service.N8N).detail().contains("ConnectException"));
        assertTrue(monitor.n8nDown());
        assertEquals(Boolean.TRUE, statuses.get(AiHealthMonitor.Service.OLLAMA).up());
        assertEquals(Boolean.TRUE, statuses.get(AiHealthMonitor.Service.QDRANT).up());
        assertFalse(statuses.get(AiHealthMonitor.Service.EXTRACTOR).configured());
        assertNull(statuses.get(AiHealthMonitor.Service.EXTRACTOR).up());

        AiHealthMonitor.Capabilities capabilities = monitor.capabilities();
        assertEquals(Boolean.FALSE, capabilities.vision(), "Model không báo vision");
        assertEquals(Boolean.TRUE, capabilities.modelInstalled());
        assertNull(capabilities.ocr(), "Extractor chưa cấu hình: không đoán OCR");
        assertTrue(calls.contains("GET http://ollama.test/api/version {}"), "Bỏ dấu / cuối URL: " + calls);
        assertTrue(calls.stream().anyMatch(call -> call.startsWith("GET http://qdrant.test/healthz")
                && call.contains("api-key")), calls.toString());
        assertTrue(calls.contains("POST http://ollama.test/api/show {\"model\":\"qwen3.5:9b\"}"), calls.toString());
    }

    @Test
    void oldOllamaWithoutCapabilitiesLeavesVisionUnknown() {
        assertNull(AiHealthMonitor.hasCapability("{\"modelfile\":\"...\"}", "vision"));
        assertEquals(Boolean.TRUE, AiHealthMonitor.hasCapability("{\"capabilities\":[\"completion\",\"vision\"]}", "vision"));
        assertNull(AiHealthMonitor.hasCapability("not json", "vision"));
    }
}
