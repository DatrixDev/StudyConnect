package com.studyconnect.server.network.file;

import com.studyconnect.server.model.dao.AiAttachmentDAO;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;

public class AiFileUploadHandler implements Runnable {
    private final Socket socket;
    private final AiAttachmentDAO attachmentDAO;
    public AiFileUploadHandler(Socket socket) {
        this.socket = socket;
        this.attachmentDAO = new AiAttachmentDAO();
    }

    @Override
    public void run() {

    }

    public void handleUpload(DataInputStream inputStream , DataOutputStream outputStream) throws IOException {

    }
}
