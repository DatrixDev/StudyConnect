package com.studyconnect.server.network.tcp;

import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.FrameData;
import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.common.util.JsonUtils;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;


final class TestPeers {
    private TestPeers() {
    }

    record Reply(StatusCode status, String message, String data) {
    }

    record Event(String type, String data) {
    }


    static final class Peer implements AutoCloseable {
        private final Socket socket;
        private final DataInputStream input;
        private final DataOutputStream output;
        private final Map<String, CompletableFuture<Reply>> pending = new ConcurrentHashMap<>();
        private final BlockingQueue<Event> queue = new LinkedBlockingQueue<>();
        final List<Event> events = new CopyOnWriteArrayList<>();
        volatile String token;
        private volatile boolean closed;

        Peer(int port) throws IOException {
            socket = new Socket(InetAddress.getLoopbackAddress(), port);
            input = new DataInputStream(socket.getInputStream());
            output = new DataOutputStream(socket.getOutputStream());
            Thread reader = new Thread(this::readLoop, "test-peer-reader");
            reader.setDaemon(true);
            reader.start();
        }

        private void readLoop() {
            try {
                while (true) {
                    String kind = input.readUTF();
                    if ("EVENT".equals(kind)) {
                        Event event = new Event(input.readUTF(), FrameData.read(input));
                        input.readLong();
                        events.add(event);
                        queue.add(event);
                        continue;
                    }
                    String id = input.readUTF();
                    StatusCode status = StatusCode.valueOf(input.readUTF());
                    String message = input.readUTF();
                    String data = FrameData.read(input);
                    input.readLong();
                    CompletableFuture<Reply> future = pending.remove(id);
                    if (future != null) future.complete(new Reply(status, message, data));
                }
            } catch (IOException failure) {
                closed = true;
                pending.values().forEach(future -> future.completeExceptionally(failure));
            }
        }

        String ok(ActionType action, Object payload) throws Exception {
            Reply reply = request(action, payload);
            assertEquals(StatusCode.SUCCESS, reply.status(), action + ": " + reply.message());
            return reply.data();
        }

        Reply request(ActionType action, Object payload) throws Exception {
            String id = UUID.randomUUID().toString();
            CompletableFuture<Reply> future = new CompletableFuture<>();
            pending.put(id, future);
            if (closed) throw new IOException("Kết nối đã đóng");
            synchronized (output) {
                output.writeUTF(id);
                output.writeUTF(action.name());
                output.writeBoolean(token != null);
                if (token != null) output.writeUTF(token);
                FrameData.write(output, payload == null ? "" : JsonUtils.toJson(payload));
                output.writeLong(System.currentTimeMillis());
                output.flush();
            }
            return future.get(10, TimeUnit.SECONDS);
        }

        Event awaitEvent(String type) throws InterruptedException {
            long deadline = System.currentTimeMillis() + 5000;
            List<Event> skipped = new ArrayList<>();
            try {
                while (System.currentTimeMillis() < deadline) {
                    Event event = queue.poll(deadline - System.currentTimeMillis(), TimeUnit.MILLISECONDS);
                    if (event == null) break;
                    if (event.type().equals(type)) return event;
                    skipped.add(event);
                }
            } finally {

                List<Event> rest = new ArrayList<>();
                queue.drainTo(rest);
                skipped.stream().filter(event -> !event.type().equals("ONLINE_USERS_UPDATED")).forEach(queue::add);
                queue.addAll(rest);
            }
            fail("Không nhận được sự kiện " + type);
            return null;
        }


        void drainEvents() {
            queue.clear();
        }

        void assertNoEvent(String type, long waitMillis) throws InterruptedException {
            Thread.sleep(waitMillis);
            List<Event> rest = new ArrayList<>();
            queue.drainTo(rest);
            assertTrue(rest.stream().noneMatch(event -> event.type().equals(type)), "Không được nhận " + type);
            queue.addAll(rest);
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }
}
