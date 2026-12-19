package com.studyconnect.server.network.tcp;

import com.studyconnect.common.dto.DocumentCommandDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.DocumentEventDTO;
import com.studyconnect.common.dto.GroupCommandDTO;
import com.studyconnect.common.dto.ProtocolHelloDTO;
import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.ProtocolInfo;
import com.studyconnect.common.protocol.StatusCode;
import com.studyconnect.common.util.DocumentFormats;
import com.studyconnect.common.util.JsonUtils;
import com.studyconnect.server.network.session.SessionManager;
import com.studyconnect.server.network.tcp.TestPeers.Peer;
import com.studyconnect.server.network.tcp.TestPeers.Reply;
import com.studyconnect.server.network.udp.AudioRelayServer;
import com.studyconnect.server.service.AuthService;
import com.studyconnect.server.service.DocumentService;
import com.studyconnect.server.service.DocumentTestFixture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;


class DocumentSocketTest {
    private final SessionManager sessions = SessionManager.getInstance();
    private final List<Peer> peers = new CopyOnWriteArrayList<>();
    private DocumentTestFixture f;
    private RequestRouter router;
    private ServerSocket serverSocket;
    private ClientConnectionManager connections;
    private AudioRelayServer audioRelay;

    @BeforeEach
    void startServer() throws Exception {
        f = new DocumentTestFixture(701, 1024 * 1024);
        connections = new ClientConnectionManager();
        audioRelay = new AudioRelayServer(0, InetAddress.getLoopbackAddress());
        router = new RequestRouter(connections, audioRelay, new AuthService(f.users, sessions), f.users, f.groups,
                f.study, f.documents);
        serverSocket = new ServerSocket(0, 20, InetAddress.getLoopbackAddress());
        Thread acceptor = new Thread(() -> {
            while (!serverSocket.isClosed()) {
                try {
                    Socket socket = serverSocket.accept();
                    ClientHandler handler = new ClientHandler(socket, router, connections, message -> { }, null);
                    connections.register(handler);
                    Thread thread = new Thread(handler, "test-client-handler");
                    thread.setDaemon(true);
                    thread.start();
                } catch (IOException closed) {
                    return;
                }
            }
        }, "test-acceptor");
        acceptor.setDaemon(true);
        acceptor.start();
    }

    @AfterEach
    void stopServer() throws Exception {
        for (Peer peer : peers) peer.close();
        serverSocket.close();
        connections.closeAll();
        audioRelay.close();
        for (long id : new long[]{f.an, f.binh, f.chi, f.dung}) sessions.removeUserSessions(id);
    }

    private Peer connect(long userId, boolean modern) throws Exception {
        Peer peer = new Peer(serverSocket.getLocalPort());
        peers.add(peer);
        if (modern) {
            ProtocolHelloDTO hello = JsonUtils.fromJson(peer.ok(ActionType.CLIENT_HELLO,
                    new ProtocolHelloDTO(ProtocolInfo.CURRENT, "test")), ProtocolHelloDTO.class);
            assertTrue(hello.hasFeature(ProtocolInfo.FEATURE_DOCUMENT_LIBRARY));
            assertEquals(1024 * 1024, hello.getMaxDocumentBytes());
            assertEquals(DocumentFormats.extensions(), hello.getDocumentExtensions());
        }
        peer.token = sessions.createSession(userId);
        peer.ok(ActionType.RESUME_SESSION, null);
        return peer;
    }

    private static List<DocumentDTO> list(String json) {
        return List.of(JsonUtils.fromJson(json, DocumentDTO[].class));
    }

    private static DocumentEventDTO documentEvent(Peer peer) throws InterruptedException {
        return JsonUtils.fromJson(peer.awaitEvent("DOCUMENT_UPDATED").data(), DocumentEventDTO.class);
    }

    @Test
    void groupDocumentsReachOnlyMembersOverTheWire() throws Exception {
        Peer an = connect(f.an, true);
        Peer binh = connect(f.binh, true);
        Peer dung = connect(f.dung, true);
        Peer legacy = connect(f.dung, false);

        DocumentService.Saved saved = f.upload(f.binh, DocumentTestFixture.meta("Đề thi riêng", "CTDL",
                DocumentDTO.STUDY_GROUP, f.privateGroup.getId()), "de-thi.pdf", 1000);
        router.publishDocumentChange(saved.change());
        long id = saved.document().getId();
        assertEquals(id, documentEvent(an).getDocumentId());
        assertEquals(DocumentEventDTO.CREATED, documentEvent(binh).getChange());
        dung.assertNoEvent("DOCUMENT_UPDATED", 300);
        legacy.assertNoEvent("DOCUMENT_UPDATED", 100);

        List<DocumentDTO> forMember = list(an.ok(ActionType.DOCUMENT_SEARCH,
                DocumentCommandDTO.search(DocumentCommandDTO.SCOPE_ALL, f.privateGroup.getId(), null, null, null, 0, 20)));
        assertEquals(1, forMember.size());
        assertTrue(forMember.get(0).isCanDelete(), "Chủ nhóm gỡ được tài liệu trong nhóm");
        assertFalse(forMember.get(0).isCanEdit());
        assertTrue(list(dung.ok(ActionType.DOCUMENT_SEARCH,
                DocumentCommandDTO.search(DocumentCommandDTO.SCOPE_ALL, 0, null, null, null, 0, 20))).isEmpty());
        assertEquals(StatusCode.NOT_FOUND, dung.request(ActionType.DOCUMENT_GET, DocumentCommandDTO.forDocument(id)).status());
        assertEquals(StatusCode.NOT_FOUND, dung.request(ActionType.DOCUMENT_DELETE, DocumentCommandDTO.forDocument(id)).status());
        assertEquals(StatusCode.BAD_REQUEST, legacy.request(ActionType.DOCUMENT_SEARCH, null).status(),
                "Client cũ nhận lỗi rõ ràng thay vì dữ liệu lạ");


        f.groups.removeMember(f.an, GroupCommandDTO.forUser(f.privateGroup.getChatGroupId(), f.binh));
        assertEquals(StatusCode.NOT_FOUND, binh.request(ActionType.DOCUMENT_GET, DocumentCommandDTO.forDocument(id)).status());
        assertNotNull(JsonUtils.fromJson(an.ok(ActionType.DOCUMENT_GET, DocumentCommandDTO.forDocument(id)), DocumentDTO.class));

        binh.drainEvents();
        Reply deleted = an.request(ActionType.DOCUMENT_DELETE, DocumentCommandDTO.forDocument(id));
        assertEquals(StatusCode.SUCCESS, deleted.status());
        assertEquals(DocumentEventDTO.DELETED, documentEvent(an).getChange());
        binh.assertNoEvent("DOCUMENT_UPDATED", 300);
        assertEquals(StatusCode.NOT_FOUND, an.request(ActionType.DOCUMENT_GET, DocumentCommandDTO.forDocument(id)).status());
    }

    @Test
    void publicDocumentsEditReportAndAdminModeration() throws Exception {
        Peer an = connect(f.an, true);
        Peer dung = connect(f.dung, true);
        DocumentService.Saved saved = f.upload(f.an, DocumentTestFixture.meta("Đề cương", "Giải tích",
                DocumentDTO.PUBLIC, 0), "de-cuong.docx", 2000);
        router.publishDocumentChange(saved.change());
        long id = saved.document().getId();
        assertEquals(id, documentEvent(dung).getDocumentId(), "Tài liệu công khai: mọi Client v2 làm mới");

        DocumentCommandDTO edit = DocumentTestFixture.meta("Đề cương (sửa)", "Giải tích 1", DocumentDTO.PUBLIC, 0);
        edit.setDocumentId(id);
        assertEquals(StatusCode.FORBIDDEN, dung.request(ActionType.DOCUMENT_UPDATE, edit).status());
        DocumentDTO updated = JsonUtils.fromJson(an.ok(ActionType.DOCUMENT_UPDATE, edit), DocumentDTO.class);
        assertEquals("Giải tích 1", updated.getSubject());

        assertEquals(StatusCode.BAD_REQUEST, an.request(ActionType.DOCUMENT_REPORT,
                DocumentCommandDTO.report(id, DocumentCommandDTO.REASON_SPAM, null)).status(), "Không tự báo cáo");
        dung.ok(ActionType.DOCUMENT_REPORT, DocumentCommandDTO.report(id, DocumentCommandDTO.REASON_COPYRIGHT, "Sách có bản quyền"));
        assertEquals(StatusCode.CONFLICT, dung.request(ActionType.DOCUMENT_REPORT,
                DocumentCommandDTO.report(id, DocumentCommandDTO.REASON_SPAM, null)).status());

        dung.drainEvents();
        router.moderateDocument(id, DocumentDTO.HIDDEN, "Vi phạm bản quyền");
        assertEquals(DocumentEventDTO.DELETED, documentEvent(dung).getChange());
        assertEquals(StatusCode.NOT_FOUND, dung.request(ActionType.DOCUMENT_GET, DocumentCommandDTO.forDocument(id)).status());
        DocumentDTO own = JsonUtils.fromJson(an.ok(ActionType.DOCUMENT_GET, DocumentCommandDTO.forDocument(id)), DocumentDTO.class);
        assertTrue(own.isHidden(), "Người tải lên thấy tài liệu của mình đang bị ẩn");
        assertEquals(0, f.documentDAO.countOpenReports());
    }
}
