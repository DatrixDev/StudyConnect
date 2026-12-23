package com.studyconnect.server.network.tcp;

import com.studyconnect.common.protocol.FrameData;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.Request;
import com.studyconnect.common.protocol.Response;
import com.studyconnect.common.protocol.ServerEvent;
import com.studyconnect.common.protocol.ServerFrameType;
import com.studyconnect.common.protocol.StatusCode;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.FilterInputStream;
import java.io.FilterOutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;

public class ClientHandler implements Runnable {
    private final Socket socket;
    private final RequestRouter requestRouter;
    private final ClientConnectionManager connectionManager;
    private final Consumer<String> logConsumer;
    private final Runnable disconnectCallback;
    private final com.studyconnect.server.network.guard.ServerTls tls;
    private volatile boolean encrypted;
    private final Object writeLock = new Object();
    private final long connectedAt = System.currentTimeMillis();
    private final String connectionId = UUID.randomUUID().toString();
    private final LongAdder receivedBytes = new LongAdder();
    private final LongAdder sentBytes = new LongAdder();
    private final LongAdder requests = new LongAdder();
    private final LongAdder responses = new LongAdder();

    private volatile long lastActivityAt = connectedAt;

    private volatile int protocolVersion = com.studyconnect.common.protocol.ProtocolInfo.VERSION_LEGACY;
    private volatile boolean demoSimulation;

    public boolean isDemoSimulation() { return demoSimulation; }
    public void setDemoSimulation(boolean value) { demoSimulation = value; }
    private volatile DataInputStream input;
    private volatile DataOutputStream output;

    public ClientHandler(
            Socket socket,
            RequestRouter requestRouter,
            ClientConnectionManager connectionManager,
            Consumer<String> logConsumer,
            Runnable disconnectCallback
    ) {
        this(socket, requestRouter, connectionManager, logConsumer, disconnectCallback,
                com.studyconnect.server.network.guard.ServerTls.disabled());
    }

    public ClientHandler(
            Socket socket,
            RequestRouter requestRouter,
            ClientConnectionManager connectionManager,
            Consumer<String> logConsumer,
            Runnable disconnectCallback,
            com.studyconnect.server.network.guard.ServerTls tls
    ) {
        this.tls = Objects.requireNonNull(tls, "tls");
        this.socket = Objects.requireNonNull(socket, "socket");
        this.requestRouter = Objects.requireNonNull(
                requestRouter,
                "requestRouter"
        );
        this.connectionManager = Objects.requireNonNull(
                connectionManager,
                "connectionManager"
        );
        this.logConsumer = logConsumer;
        this.disconnectCallback = disconnectCallback;
    }

    @Override
    public void run() {
        try {

            com.studyconnect.server.network.guard.ServerTls.Opened opened = tls.open(socket, 15_000);
            encrypted = opened.encrypted();
            input = new DataInputStream(
                    new FilterInputStream(opened.input()) {
                        @Override
                        public int read() throws IOException {
                            int value = in.read();
                            if (value >= 0) receivedBytes.increment();
                            return value;
                        }

                        @Override
                        public int read(byte[] buffer, int offset, int length) throws IOException {
                            int count = in.read(buffer, offset, length);
                            if (count > 0) receivedBytes.add(count);
                            return count;
                        }
                    }
            );
            output = new DataOutputStream(
                    new FilterOutputStream(opened.socket().getOutputStream()) {
                        @Override
                        public void write(int value) throws IOException {
                            out.write(value);
                            sentBytes.increment();
                        }

                        @Override
                        public void write(byte[] buffer, int offset, int length) throws IOException {
                            out.write(buffer, offset, length);
                            sentBytes.add(length);
                        }
                    }
            );

            while (isOpen()) {
                try {
                    Request<String> request = readRequest();
                    lastActivityAt = System.currentTimeMillis();

                    log(
                            "[" + getRemoteAddress() + "] "
                                    + "Action: " + request.getAction()
                                    + " | RequestId: "
                                    + request.getRequestId()
                    );

                    Response<String> response =
                            requestRouter.route(request, this);

                    if (response == RequestRouter.DEFERRED) {
                        log("[" + getRemoteAddress() + "] " + request.getAction() + " đang xử lý nền");
                        continue;
                    }
                    sendResponse(response);

                    log(
                            "[" + getRemoteAddress() + "] "
                                    + "Response " + request.getAction() + ": "
                                    + response.getStatusCode()
                                    + " - "
                                    + response.getMessage()
                    );
                } catch (InvalidActionException exception) {
                    log(
                            "Client gửi Action không hợp lệ: "
                                    + exception.getActionName()
                    );
                    sendResponse(Response.error(
                            exception.getRequestId(),
                            StatusCode.BAD_REQUEST,
                            "Action không hợp lệ: "
                                    + exception.getActionName()
                    ));
                } catch (IllegalArgumentException exception) {
                    log(
                            "Request không hợp lệ: "
                                    + exception.getMessage()
                    );
                    sendResponse(Response.error(
                            null,
                            StatusCode.BAD_REQUEST,
                            "Request không hợp lệ: "
                                    + exception.getMessage()
                    ));
                }
            }
        } catch (SocketTimeoutException exception) {
            log(
                    "[CONNECTION] Đóng kết nối không hoạt động quá thời gian chờ: "
                            + getRemoteAddress()
            );
        } catch (EOFException | SocketException exception) {
            log(
                    "Client đã đóng kết nối: "
                            + getRemoteAddress()
            );
        } catch (IOException exception) {
            if (isOpen()) {
                log(
                        "Lỗi giao tiếp với client "
                                + getRemoteAddress()
                                + ": "
                                + exception.getMessage()
                );
            }
        } finally {
            connectionManager.unregister(this);
            close();
            if (disconnectCallback != null) {
                disconnectCallback.run();
            }
        }
    }

    private Request<String> readRequest()
            throws IOException {
        DataInputStream currentInput = input;
        if (currentInput == null) {
            throw new EOFException("Input stream đã đóng");
        }

        String requestId = currentInput.readUTF();
        String actionName = currentInput.readUTF();
        boolean hasToken = currentInput.readBoolean();
        String token = hasToken
                ? currentInput.readUTF()
                : null;
        String data = FrameData.read(currentInput);
        long timestamp = currentInput.readLong();
        requests.increment();

        ActionType action;
        try {
            action = ActionType.valueOf(actionName);
        } catch (IllegalArgumentException exception) {
            throw new InvalidActionException(
                    requestId,
                    actionName
            );
        }

        Request<String> request = new Request<>(
                action,
                token,
                data
        );
        request.setRequestId(requestId);
        request.setTimestamp(timestamp);
        return request;
    }

    public void sendResponse(
            Response<String> response
    ) throws IOException {
        Objects.requireNonNull(response, "response");
        byte[] data;
        try {
            data = FrameData.encode(response.getData());
        } catch (IOException exception) {
            Response<String> tooLarge = Response.error(response.getRequestId(), StatusCode.SERVER_ERROR,
                    "Dữ liệu phản hồi quá lớn, hãy thu hẹp yêu cầu");
            response = tooLarge;
            data = FrameData.encode(null);
        }
        synchronized (writeLock) {
            DataOutputStream currentOutput = requireOutput();
            currentOutput.writeUTF(
                    ServerFrameType.RESPONSE.name()
            );
            currentOutput.writeUTF(
                    response.getRequestId() == null
                            ? ""
                            : response.getRequestId()
            );

            StatusCode statusCode = response.getStatusCode();
            currentOutput.writeUTF(
                    statusCode == null
                            ? StatusCode.SERVER_ERROR.name()
                            : statusCode.name()
            );
            currentOutput.writeUTF(
                    response.getMessage() == null
                            ? ""
                            : response.getMessage()
            );
            currentOutput.write(data);
            currentOutput.writeLong(response.getTimestamp());
            currentOutput.flush();
            responses.increment();
        }
    }

    public void sendEvent(
            ServerEvent<String> event
    ) throws IOException {
        Objects.requireNonNull(event, "event");
        Objects.requireNonNull(event.getType(), "event.type");

        byte[] data = FrameData.encode(event.getData());
        synchronized (writeLock) {
            DataOutputStream currentOutput = requireOutput();
            currentOutput.writeUTF(
                    ServerFrameType.EVENT.name()
            );
            currentOutput.writeUTF(event.getType().name());
            currentOutput.write(data);
            currentOutput.writeLong(event.getTimestamp());
            currentOutput.flush();
        }
    }

    private DataOutputStream requireOutput()
            throws IOException {
        if (!isOpen() || output == null) {
            throw new IOException(
                    "Kết nối client đã đóng"
            );
        }
        return output;
    }

    public boolean isOpen() {
        return !socket.isClosed()
                && socket.isConnected();
    }

    public String getRemoteAddress() {
        return String.valueOf(
                socket.getRemoteSocketAddress()
        );
    }

    public InetAddress getInetAddress() {
        return socket.getInetAddress();
    }

    public long getLastActivityAt() {
        return lastActivityAt;
    }

    public String getRemoteHost() {
        return socket.getInetAddress() == null
                ? "--"
                : socket.getInetAddress().getHostAddress();
    }

    public int getRemotePort() {
        return socket.getPort();
    }

    public long getConnectedAt() {
        return connectedAt;
    }

    public String getConnectionId() { return connectionId; }

    public boolean isEncrypted() { return encrypted; }
    public int getProtocolVersion() { return protocolVersion; }
    public void setProtocolVersion(int protocolVersion) {
        this.protocolVersion = Math.max(com.studyconnect.common.protocol.ProtocolInfo.VERSION_LEGACY, protocolVersion);
    }

    public boolean supportsEvent(com.studyconnect.common.protocol.ServerEventType type) {
        return type != null && protocolVersion >= type.getMinProtocolVersion();
    }
    public long getReceivedBytes() { return receivedBytes.sum(); }
    public long getSentBytes() { return sentBytes.sum(); }
    public long getRequestCount() { return requests.sum(); }
    public long getResponseCount() { return responses.sum(); }

    public void close() {
        if (socket.isClosed()) {
            return;
        }
        try {
            socket.close();
        } catch (IOException exception) {
            log(
                    "Không thể đóng socket: "
                            + exception.getMessage()
            );
        }
    }

    private void log(String message) {
        if (logConsumer != null) {
            logConsumer.accept(message);
        } else {
            System.out.println(message);
        }
    }

    private static class InvalidActionException
            extends IllegalArgumentException {
        private final String requestId;
        private final String actionName;

        InvalidActionException(
                String requestId,
                String actionName
        ) {
            super("Action không hợp lệ: " + actionName);
            this.requestId = requestId;
            this.actionName = actionName;
        }

        String getRequestId() {
            return requestId;
        }

        String getActionName() {
            return actionName;
        }
    }
}
