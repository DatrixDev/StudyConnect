package com.studyconnect.server.service.ai;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiGatewayTest {
    private final FakeAiTransport transport = new FakeAiTransport();
    private AiGateway gateway;

    private AiGateway gateway(int maxRetries, int circuitFailures, int threads, int queue, int perUser) {
        AiSettings settings = new AiSettings("http://n8n.test/chat", "http://n8n.test/ingest", "", "", "", "", "", "",
                true, Duration.ofSeconds(5), Duration.ofSeconds(5), maxRetries, circuitFailures,
                Duration.ofSeconds(60), threads, queue, perUser, 100, 10, 8000, Duration.ofSeconds(30), 25, "", "");
        gateway = new AiGateway(settings, transport);
        return gateway;
    }

    @AfterEach
    void stop() {
        if (gateway != null) gateway.shutdown();
    }

    /** Job ghi lại kết quả; run gọi workflow CHAT một lần. */
    static final class Recorder implements AiGateway.Job {
        final CountDownLatch done = new CountDownLatch(1);
        final List<AiGateway.Outcome> outcomes = new CopyOnWriteArrayList<>();
        final AtomicInteger started = new AtomicInteger();
        volatile JsonObject result;

        @Override
        public void started() {
            started.incrementAndGet();
        }

        @Override
        public void run(AiGateway.Call call) throws AiException {
            result = call.post(AiGateway.Target.CHAT, "http://n8n.test/chat", new JsonObject(), Duration.ofSeconds(5));
        }

        @Override
        public void finished(AiGateway.Outcome outcome) {
            outcomes.add(outcome);
            done.countDown();
        }

        AiGateway.Outcome await() throws InterruptedException {
            assertTrue(done.await(5, TimeUnit.SECONDS), "Job phải kết thúc");
            return outcomes.get(0);
        }
    }

    @Test
    void retriesTransientErrorsOnlyAndCountsAttempts() throws Exception {
        gateway(1, 5, 1, 4, 2);
        transport.then(body -> { throw new AiException(AiException.Code.UNAVAILABLE, "mất kết nối"); })
                .then(body -> FakeAiTransport.answer("ok", "CHAT"));
        Recorder first = new Recorder();
        gateway.submit(AiGateway.Lane.INTERACTIVE, 7L, "c1", first);
        AiGateway.Outcome outcome = first.await();
        assertEquals(AiGateway.Status.COMPLETED, outcome.status());
        assertEquals(2, outcome.attempts(), "Lỗi kết nối được thử lại một lần");
        assertEquals("ok", first.result.get("answer").getAsString());

        transport.then(body -> { throw new AiException(AiException.Code.REJECTED, "Tệp không đọc được"); });
        Recorder rejected = new Recorder();
        gateway.submit(AiGateway.Lane.INTERACTIVE, 7L, "c2", rejected);
        AiGateway.Outcome failed = rejected.await();
        assertEquals(AiGateway.Status.FAILED, failed.status());
        assertEquals(1, failed.attempts(), "Lỗi nghiệp vụ không thử lại");
        assertEquals(AiException.Code.REJECTED, failed.error().code());
        assertEquals(1, gateway.snapshot().recentErrors().size());
        assertEquals(0, gateway.pendingFor(7L), "Hết chờ thì trả lại chỗ cho người dùng");
    }

    @Test
    void circuitBreakerFailsFastAfterRepeatedOutages() throws Exception {
        gateway(0, 2, 1, 4, 5);
        transport.otherwise(body -> { throw new AiException(AiException.Code.UNAVAILABLE, "n8n tắt"); });
        for (int i = 0; i < 2; i++) {
            Recorder job = new Recorder();
            gateway.submit(AiGateway.Lane.INTERACTIVE, 1L, "down-" + i, job);
            assertEquals(AiGateway.Status.FAILED, job.await().status());
        }
        assertEquals(CircuitBreaker.State.OPEN, gateway.breaker(AiGateway.Target.CHAT).state());
        int calls = transport.urls().size();
        Recorder fast = new Recorder();
        gateway.submit(AiGateway.Lane.INTERACTIVE, 1L, "down-fast", fast);
        AiGateway.Outcome outcome = fast.await();
        assertEquals(AiException.Code.UNAVAILABLE, outcome.error().code());
        assertTrue(outcome.error().getMessage().contains("tạm ngắt"), outcome.error().getMessage());
        assertEquals(calls, transport.urls().size(), "Đang ngắt thì không gọi n8n");
        assertEquals(CircuitBreaker.State.CLOSED, gateway.breaker(AiGateway.Target.INGEST).state(),
                "Mỗi workflow có circuit riêng");
    }

    @Test
    void cancelsQueuedAndRunningJobsExactlyOnce() throws Exception {
        gateway(0, 5, 1, 4, 5);
        transport.hold();
        Recorder running = new Recorder();
        Recorder queued = new Recorder();
        gateway.submit(AiGateway.Lane.INTERACTIVE, 3L, "run", running);
        assertTrue(transport.awaitEntered(5000), "Job đầu đang chờ n8n");
        gateway.submit(AiGateway.Lane.INTERACTIVE, 3L, "wait", queued);

        assertTrue(gateway.cancel("wait"));
        AiGateway.Outcome queuedOutcome = queued.await();
        assertEquals(AiGateway.Status.CANCELLED, queuedOutcome.status());
        assertEquals(0, queued.started.get(), "Job bị hủy khi còn trong hàng đợi không chạy");

        assertTrue(gateway.cancel("run"));
        assertEquals(AiGateway.Status.CANCELLED, running.await().status());
        assertNull(running.result);
        Thread.sleep(100);
        assertEquals(1, running.outcomes.size(), "finished chỉ gọi một lần");
        assertEquals(1, queued.outcomes.size());
        assertFalse(gateway.cancel("run"), "Đã xong thì không còn để hủy");
        assertEquals(2, gateway.snapshot().cancelled());
    }

    @Test
    void limitsPendingRequestsPerUserAndQueueCapacity() throws Exception {
        gateway(0, 5, 1, 1, 2);
        transport.hold();
        gateway.submit(AiGateway.Lane.INTERACTIVE, 9L, "a", new Recorder());
        assertTrue(transport.awaitEntered(5000));
        gateway.submit(AiGateway.Lane.INTERACTIVE, 9L, "b", new Recorder());
        assertFalse(gateway.canAccept(9L));
        AiException perUser = assertThrows(AiException.class,
                () -> gateway.submit(AiGateway.Lane.INTERACTIVE, 9L, "c", new Recorder()));
        assertEquals(AiException.Code.BUSY, perUser.code());

        AiException full = assertThrows(AiException.class,
                () -> gateway.submit(AiGateway.Lane.INTERACTIVE, 10L, "d", new Recorder()));
        assertEquals(AiException.Code.BUSY, full.code(), "1 đang chạy + 1 trong hàng đợi = đầy");
        assertTrue(gateway.canAccept(10L), "Người bị từ chối vì hàng đợi đầy không bị giữ chỗ");
        assertEquals(2, gateway.snapshot().rejected());
        transport.release();
    }
}
