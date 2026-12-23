package com.studyconnect.server.demo;

import com.google.gson.*;
import com.studyconnect.common.protocol.*;
import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.common.dto.*;
import java.io.*;
import java.net.*;
import javax.net.ssl.*;
import java.util.*;

final class DemoPeer implements AutoCloseable {
    final Socket socket;
    final DataInputStream input;
    final DataOutputStream output;
    final DemoConfig config;
    String token;
    long events;
    DemoPeer(DemoConfig config) throws Exception {
        this.config = config;
        socket = connect(config, config.server.getTcpPort());
        input = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        output = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
        try { call(ActionType.CLIENT_HELLO, new ProtocolHelloDTO(ProtocolInfo.CURRENT, DemoRegistry.APPLICATION)); }
        catch (Exception e) { socket.close(); throw e; }
    }
    static Socket connect(DemoConfig config, int port) throws Exception {
        Socket plain = new Socket();
        try {
            plain.connect(new InetSocketAddress(config.host(), port), 5000);
            plain.setSoTimeout(15000);
            if ("off".equalsIgnoreCase(config.server.getTlsMode())) return plain;
            SSLSocket tls = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                    .createSocket(plain, config.host(), port, true);
            SSLParameters parameters = tls.getSSLParameters(); parameters.setEndpointIdentificationAlgorithm("HTTPS");
            tls.setSSLParameters(parameters); tls.startHandshake(); return tls;
        } catch (Exception e) { plain.close(); throw e; }
    }
    void login(String username, String password, long expectedId) throws Exception {
        AuthResponseDTO auth = JsonUtils.fromJson(call(ActionType.LOGIN, new LoginDTO(username, password)), AuthResponseDTO.class);
        if (auth.getUser().getId() != expectedId) throw new SecurityException("Tài khoản không thuộc demo ledger");
        token = auth.getToken();
    }
    String call(ActionType action, Object payload) throws Exception {
        String id = UUID.randomUUID().toString();
        output.writeUTF(id); output.writeUTF(action.name()); output.writeBoolean(token != null);
        if (token != null) output.writeUTF(token);
        FrameData.write(output, payload == null ? "" : JsonUtils.toJson(payload));
        output.writeLong(System.currentTimeMillis()); output.flush();
        while (true) {
            String kind = input.readUTF();
            if (kind.equals("EVENT")) {
                input.readUTF(); FrameData.read(input); input.readLong(); events++; continue;
            }
            if (!kind.equals("RESPONSE") || !id.equals(input.readUTF())) throw new IOException("Sai frame phản hồi demo");
            String status = input.readUTF(), message = input.readUTF(), data = FrameData.read(input); input.readLong();
            if (!status.equals("SUCCESS")) throw new IOException(action + ": " + message);
            return data;
        }
    }
    String upload(String operation, DemoAssets.Asset asset, Object metadata) throws Exception {
        try (Socket socket = connect(config, config.server.getFilePort())) {
            var out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            out.writeUTF(operation); out.writeUTF(token);
            if (metadata != null) out.writeUTF(JsonUtils.toJson(metadata));
            out.writeUTF("study-demo." + asset.extension()); out.writeUTF(asset.mime());
            out.writeLong(java.nio.file.Files.size(asset.file())); java.nio.file.Files.copy(asset.file(), out); out.flush();
            var in = new DataInputStream(socket.getInputStream());
            boolean ok = in.readBoolean(); String message = in.readUTF();
            if (!ok) throw new IOException(message);
            return in.readUTF();
        }
    }
    @Override public void close() throws IOException { socket.close(); }
}
