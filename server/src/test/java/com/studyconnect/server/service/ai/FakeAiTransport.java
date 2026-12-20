package com.studyconnect.server.service.ai;

import com.google.gson.JsonObject;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Workflow n8n giả: trả lần lượt các kết quả đã xếp, ghi lại payload, có thể giữ yêu cầu lại tới khi bị hủy. */
public class FakeAiTransport implements AiTransport {
    public interface Reply {
        JsonObject answer(JsonObject body) throws AiException;
    }

    private final Deque<Reply> replies = new ArrayDeque<>();
    private final List<JsonObject> bodies = new ArrayList<>();
    private final List<String> urls = new ArrayList<>();
    private volatile CountDownLatch gate;
    private final CountDownLatch entered = new CountDownLatch(1);
    private Reply fallback = body -> {
        JsonObject json = new JsonObject();
        json.addProperty("success", true);
        json.addProperty("answer", "Trả lời mặc định");
        json.addProperty("analysis", "CHAT");
        json.addProperty("model", "test-model");
        return json;
    };

    public synchronized FakeAiTransport then(Reply reply) {
        replies.addLast(reply);
        return this;
    }

    public synchronized FakeAiTransport otherwise(Reply reply) {
        fallback = reply;
        return this;
    }

    /** Các yêu cầu sau phải chờ {@link #release()} (hoặc bị hủy) mới trả lời. */
    public void hold() {
        gate = new CountDownLatch(1);
    }

    public void release() {
        CountDownLatch current = gate;
        if (current != null) current.countDown();
    }

    public boolean awaitEntered(long millis) throws InterruptedException {
        return entered.await(millis, TimeUnit.MILLISECONDS);
    }

    public synchronized List<JsonObject> bodies() {
        return new ArrayList<>(bodies);
    }

    public synchronized List<String> urls() {
        return new ArrayList<>(urls);
    }

    @Override
    public JsonObject post(String url, JsonObject body, Duration timeout, Cancellation cancellation) throws AiException {
        Reply reply;
        synchronized (this) {
            bodies.add(body.deepCopy());
            urls.add(url);
            reply = replies.isEmpty() ? fallback : replies.removeFirst();
        }
        entered.countDown();
        CountDownLatch current = gate;
        if (current != null) {
            cancellation.onCancel(current::countDown);
            try {
                if (!current.await(10, TimeUnit.SECONDS)) throw new AiException(AiException.Code.TIMEOUT, "Hết giờ (test)");
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AiException(AiException.Code.CANCELLED, "Đã hủy");
            }
        }
        cancellation.throwIfCancelled();
        return reply.answer(body);
    }

    public static JsonObject answer(String text, String analysis) {
        JsonObject json = new JsonObject();
        json.addProperty("success", true);
        json.addProperty("answer", text);
        json.addProperty("analysis", analysis);
        json.addProperty("model", "qwen-test");
        return json;
    }
}
