package com.studyconnect.client.view.ai;

import com.studyconnect.client.view.component.MainTheme;
import com.studyconnect.common.dto.AiConversationDTO;
import com.studyconnect.common.dto.AiJobEventDTO;
import com.studyconnect.common.dto.AiMessageDTO;
import com.studyconnect.common.dto.AiSourceDTO;
import com.studyconnect.common.dto.AiStatusDTO;
import com.studyconnect.common.dto.PostAttachmentDTO;
import org.junit.jupiter.api.Test;

import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import javax.swing.text.BadLocationException;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiAsianPanelTest {
    /** Ghi lại các thao tác panel yêu cầu controller làm. */
    static final class Recorder implements AiAsianPanel.ServerActions {
        final List<String> calls = new ArrayList<>();
        File sentFile;
        AiAsianPanel.ContextSource sentSource;

        @Override
        public void search(String query) {
            calls.add("search:" + query);
        }

        @Override
        public void open(long conversationId) {
            calls.add("open:" + conversationId);
        }

        @Override
        public void rename(long conversationId, String title) {
            calls.add("rename:" + conversationId + ":" + title);
        }

        @Override
        public void delete(long conversationId) {
            calls.add("delete:" + conversationId);
        }

        @Override
        public void send(Long conversationId, String question, File file, AiAsianPanel.ContextSource source) {
            calls.add("send:" + conversationId + ":" + question);
            sentFile = file;
            sentSource = source;
        }

        @Override
        public void cancel(AiMessageDTO message) {
            calls.add("cancel:" + message.getJobId());
        }

        @Override
        public void retry(AiMessageDTO message) {
            calls.add("retry:" + message.getId());
        }
    }

    private static AiMessageDTO message(long id, String role, String content, String status) {
        AiMessageDTO message = new AiMessageDTO();
        message.setId(id);
        message.setConversationId(5);
        message.setRole(role);
        message.setContent(content);
        message.setStatus(status);
        message.setCreatedAt(System.currentTimeMillis());
        return message;
    }

    private static AiConversationDTO conversation(long id, String title, AiMessageDTO... messages) {
        AiConversationDTO conversation = new AiConversationDTO();
        conversation.setId(id);
        conversation.setTitle(title);
        conversation.setUpdatedAt(System.currentTimeMillis());
        conversation.setMessages(new ArrayList<>(List.of(messages)));
        conversation.setMessageCount(messages.length);
        return conversation;
    }

    private static void onEdt(Runnable action) throws Exception {
        SwingUtilities.invokeAndWait(action);
    }

    @Test
    void emptyHistoryUsesCompactSharedEmptyState() throws Exception {
        onEdt(() -> {
            AiAsianPanel panel = new AiAsianPanel();
            panel.enableServerHistory(new Recorder());
            panel.showConversations(List.of());
            com.studyconnect.common.ui.StateView state = panel.historyState();
            assertNotNull(state.getParent(), "Danh sách trống hiện khung trạng thái");
            assertEquals(com.studyconnect.common.ui.StateView.Kind.EMPTY, state.kind());
            assertEquals("Chưa có cuộc trò chuyện", state.titleText());
            assertTrue(state.getMaximumSize().height < 400, "Khung trạng thái gọn trong cột lịch sử hẹp");

            panel.showConversations(List.of(conversation(1, "Ôn tập đệ quy")));
            assertNull(state.getParent(), "Có cuộc trò chuyện thì bỏ khung trạng thái");
        });
    }

    @Test
    void oldServersKeepTheLocalDraftNotice() throws Exception {
        onEdt(() -> {
            AiAsianPanel panel = new AiAsianPanel();
            assertFalse(panel.isServerMode());
            assertEquals(AiAsianPanel.LEGACY_NOTICE, panel.noticeLabel().getText());
            assertEquals(List.of("pdf"), panel.chatPanel().getAllowedExtensions());
        });
    }

    @Test
    void serverHistoryShowsAnswersSourcesAndActions() throws Exception {
        Recorder actions = new Recorder();
        onEdt(() -> {
            AiAsianPanel panel = new AiAsianPanel();
            panel.setSize(1100, 700);
            panel.enableServerHistory(actions);
            assertEquals(AiAsianPanel.SERVER_NOTICE, panel.noticeLabel().getText());

            AiMessageDTO q1 = message(1, AiMessageDTO.ROLE_USER, "Ngăn xếp là gì?", AiMessageDTO.COMPLETED);
            AiMessageDTO a1 = message(2, AiMessageDTO.ROLE_ASSISTANT,
                    "Ngăn xếp là **LIFO** <script>alert(1)</script>", AiMessageDTO.COMPLETED);
            a1.setAnalysis(AiMessageDTO.ANALYSIS_RAG);
            AiSourceDTO source = new AiSourceDTO();
            source.setSourceType("document");
            source.setId(21);
            source.setTitle("Giáo trình CTDL");
            source.setPage(3);
            a1.setSources(List.of(source));
            AiMessageDTO q2 = message(3, AiMessageDTO.ROLE_USER, "Ví dụ?", AiMessageDTO.COMPLETED);
            q2.setAttachmentName("bai-tap.png");
            AiMessageDTO a2 = message(4, AiMessageDTO.ROLE_ASSISTANT, "Ví dụ: chồng đĩa.", AiMessageDTO.COMPLETED);
            a2.setAnalysis(AiMessageDTO.ANALYSIS_OCR);

            panel.showConversations(List.of(conversation(5, "Ôn CTDL"), conversation(6, "Khác")));
            panel.showServerConversation(conversation(5, "Ôn CTDL", q1, a1, q2, a2));
            List<AiMessageView> views = panel.chatPanel().messageViews();
            assertEquals(4, views.size());
            assertNull(views.get(1).retryButton(), "Chỉ tạo lại câu trả lời mới nhất");
            assertNotNull(views.get(1).copyButton());
            assertNotNull(views.get(3).retryButton());
            views.get(3).retryButton().doClick();
            assertEquals("retry:4", actions.calls.get(actions.calls.size() - 1));

            AiMessageView.HtmlView html = find(views.get(1), AiMessageView.HtmlView.class);
            assertNotNull(html);
            try {
                String text = html.getDocument().getText(0, html.getDocument().getLength());
                assertTrue(text.contains("<script>alert(1)</script>"), "Thẻ HTML hiện thành chữ: " + text);
            } catch (BadLocationException exception) {
                throw new AssertionError(exception);
            }
            assertTrue(labels(views.get(1)).contains("[1] Giáo trình CTDL – trang 3"), labels(views.get(1)).toString());
            assertTrue(labels(views.get(1)).contains("Tài liệu"));
            assertTrue(labels(views.get(3)).contains("OCR"), "Phân biệt OCR với Vision");
            assertTrue(labels(views.get(2)).contains("bai-tap.png"));
            assertTrue(panel.chatPanel().isSendEnabled());
        });
    }

    @Test
    void pendingAnswerBlocksSendingUntilTheEventArrives() throws Exception {
        Recorder actions = new Recorder();
        onEdt(() -> {
            AiAsianPanel panel = new AiAsianPanel();
            panel.enableServerHistory(actions);
            panel.chatPanel().setPrompt("Giải thích đệ quy");
            panel.chatPanel().sendButton().doClick();
            assertEquals("send:null:Giải thích đệ quy", actions.calls.get(0));
            assertFalse(panel.chatPanel().isSendEnabled(), "Không gửi hai lần khi đang chờ Server");

            AiJobEventDTO queued = new AiJobEventDTO();
            queued.setJobId(70);
            queued.setStatus(AiJobEventDTO.QUEUED);
            queued.setConversation(conversation(9, "Giải thích đệ quy"));
            queued.setUserMessage(message(11, AiMessageDTO.ROLE_USER, "Giải thích đệ quy", AiMessageDTO.COMPLETED));
            AiMessageDTO pending = message(12, AiMessageDTO.ROLE_ASSISTANT, "", AiMessageDTO.PENDING);
            pending.setConversationId(9);
            pending.setJobId(70L);
            queued.setMessage(pending);
            panel.questionAccepted(queued);
            assertEquals("", panel.chatPanel().getQuestion());
            assertEquals(9, panel.getActiveServerConversation().getId());
            assertEquals(1, panel.getConversations().size());
            assertFalse(panel.chatPanel().isSendEnabled());
            AiMessageView answer = panel.chatPanel().messageViews().get(1);
            assertNotNull(answer.cancelButton());
            answer.cancelButton().doClick();
            assertEquals("cancel:70", actions.calls.get(actions.calls.size() - 1));
            assertTrue(labels(answer).contains("Đang chờ đến lượt xử lý…"), "Câu trả lời đang xếp hàng hiện đúng tiến trình");

            AiJobEventDTO running = new AiJobEventDTO();
            running.setJobId(70);
            running.setStatus(AiJobEventDTO.RUNNING);
            running.setConversation(conversation(9, "Giải thích đệ quy"));
            running.setMessage(pending);
            panel.applyJobEvent(running);
            assertTrue(labels(panel.chatPanel().messageViews().get(1)).contains("Nexora đang trả lời…"));

            AiJobEventDTO done = new AiJobEventDTO();
            done.setJobId(70);
            done.setStatus(AiJobEventDTO.COMPLETED);
            done.setConversation(conversation(9, "Giải thích đệ quy"));
            AiMessageDTO completed = message(12, AiMessageDTO.ROLE_ASSISTANT, "Hàm tự gọi lại.", AiMessageDTO.COMPLETED);
            completed.setConversationId(9);
            completed.setAnalysis(AiMessageDTO.ANALYSIS_VISION);
            done.setMessage(completed);
            panel.applyJobEvent(done);
            assertTrue(panel.chatPanel().isSendEnabled());
            assertEquals(2, panel.chatPanel().messageViews().size(), "Cập nhật đúng tin nhắn, không thêm bản sao");
            assertTrue(labels(panel.chatPanel().messageViews().get(1)).contains("Vision"));

            AiJobEventDTO other = new AiJobEventDTO();
            other.setConversation(conversation(30, "Cuộc khác"));
            AiMessageDTO foreign = message(99, AiMessageDTO.ROLE_ASSISTANT, "x", AiMessageDTO.COMPLETED);
            foreign.setConversationId(30);
            other.setMessage(foreign);
            panel.applyJobEvent(other);
            assertEquals(2, panel.chatPanel().messageViews().size(), "Sự kiện của cuộc khác không chen vào");
            assertEquals(30, panel.getConversations().get(0).getId(), "Cuộc vừa có trả lời lên đầu danh sách");
        });
    }

    @Test
    void lateQueuedReplyDoesNotUndoAFinishedAnswer() throws Exception {
        Recorder actions = new Recorder();
        onEdt(() -> {
            // Cuộc đang mở: sự kiện FAILED (n8n bị ngắt mạch) đến trước phản hồi QUEUED của cùng job.
            AiAsianPanel panel = new AiAsianPanel();
            panel.enableServerHistory(actions);
            panel.showServerConversation(conversation(9, "Đệ quy",
                    message(11, AiMessageDTO.ROLE_USER, "Câu 1", AiMessageDTO.COMPLETED),
                    message(12, AiMessageDTO.ROLE_ASSISTANT, "Trả lời 1", AiMessageDTO.COMPLETED)));
            AiMessageDTO failed = message(14, AiMessageDTO.ROLE_ASSISTANT, "", AiMessageDTO.FAILED);
            failed.setConversationId(9);
            AiJobEventDTO failedEvent = new AiJobEventDTO();
            failedEvent.setJobId(81);
            failedEvent.setStatus(AiJobEventDTO.FAILED);
            failedEvent.setConversation(conversation(9, "Đệ quy"));
            failedEvent.setMessage(failed);
            panel.applyJobEvent(failedEvent);

            AiMessageDTO pending = message(14, AiMessageDTO.ROLE_ASSISTANT, "", AiMessageDTO.PENDING);
            pending.setConversationId(9);
            pending.setJobId(81L);
            AiJobEventDTO lateQueued = new AiJobEventDTO();
            lateQueued.setJobId(81);
            lateQueued.setStatus(AiJobEventDTO.QUEUED);
            lateQueued.setConversation(conversation(9, "Đệ quy"));
            lateQueued.setUserMessage(message(13, AiMessageDTO.ROLE_USER, "Câu 2", AiMessageDTO.COMPLETED));
            lateQueued.setMessage(pending);
            panel.questionAccepted(lateQueued);
            assertTrue(panel.chatPanel().isSendEnabled(), "Phản hồi chờ đến muộn không khóa lại nút gửi");
            assertEquals(4, panel.chatPanel().messageViews().size(), "Câu hỏi vẫn được thêm");
            assertFalse(labels(panel.chatPanel().messageViews().get(3)).contains("Đang chờ đến lượt xử lý…"));
            assertFalse(actions.calls.contains("open:9"), "Đã có bản cuối thì không tải lại");

            // Job mới của cùng tin (Thử lại) vẫn hiện trạng thái chờ bình thường.
            AiJobEventDTO retried = new AiJobEventDTO();
            retried.setJobId(82);
            retried.setStatus(AiJobEventDTO.QUEUED);
            retried.setConversation(conversation(9, "Đệ quy"));
            AiMessageDTO again = message(14, AiMessageDTO.ROLE_ASSISTANT, "", AiMessageDTO.PENDING);
            again.setConversationId(9);
            again.setJobId(82L);
            retried.setMessage(again);
            panel.applyJobEvent(retried);
            assertFalse(panel.chatPanel().isSendEnabled());

            // Cuộc mới: sự kiện kết thúc đến khi Client chưa mở cuộc, nên chưa có bản cuối -> tải lại từ Server.
            Recorder fresh = new Recorder();
            AiAsianPanel other = new AiAsianPanel();
            other.enableServerHistory(fresh);
            AiMessageDTO done = message(22, AiMessageDTO.ROLE_ASSISTANT, "Xong", AiMessageDTO.COMPLETED);
            done.setConversationId(20);
            AiJobEventDTO doneEvent = new AiJobEventDTO();
            doneEvent.setJobId(90);
            doneEvent.setStatus(AiJobEventDTO.COMPLETED);
            doneEvent.setConversation(conversation(20, "Mới"));
            doneEvent.setMessage(done);
            other.applyJobEvent(doneEvent);
            AiMessageDTO waiting = message(22, AiMessageDTO.ROLE_ASSISTANT, "", AiMessageDTO.PENDING);
            waiting.setConversationId(20);
            waiting.setJobId(90L);
            AiJobEventDTO late = new AiJobEventDTO();
            late.setJobId(90);
            late.setStatus(AiJobEventDTO.QUEUED);
            late.setConversation(conversation(20, "Mới"));
            late.setUserMessage(message(21, AiMessageDTO.ROLE_USER, "Hỏi", AiMessageDTO.COMPLETED));
            late.setMessage(waiting);
            other.questionAccepted(late);
            assertTrue(other.chatPanel().isSendEnabled());
            assertEquals("open:20", fresh.calls.get(fresh.calls.size() - 1), "Tải lại cuộc để lấy câu trả lời cuối");
        });
    }

    @Test
    void failuresStatusAndRemoval() throws Exception {
        Recorder actions = new Recorder();
        onEdt(() -> {
            AiAsianPanel panel = new AiAsianPanel();
            panel.enableServerHistory(actions);
            AiMessageDTO failed = message(2, AiMessageDTO.ROLE_ASSISTANT, "", AiMessageDTO.FAILED);
            failed.setErrorMessage("Không đọc được nội dung tệp PDF");
            panel.showServerConversation(conversation(5, "Lỗi",
                    message(1, AiMessageDTO.ROLE_USER, "Đọc tệp", AiMessageDTO.COMPLETED), failed));
            AiMessageView view = panel.chatPanel().messageViews().get(1);
            assertTrue(labels(view).contains("Không đọc được nội dung tệp PDF"));
            assertEquals("Thử lại", view.retryButton().getText());

            panel.chatPanel().setPrompt("Câu mới");
            panel.chatPanel().sendButton().doClick();
            panel.questionRejected("Bạn đã dùng hết 200 lượt hỏi Nexora AI hôm nay");
            assertEquals("Câu mới", panel.chatPanel().getQuestion(), "Giữ câu hỏi để gửi lại");
            assertTrue(panel.chatPanel().isSendEnabled());
            assertEquals(MainTheme.DANGER, panel.subtitleLabel().getForeground());

            AiStatusDTO status = new AiStatusDTO();
            status.setState(AiStatusDTO.READY);
            status.setDailyLimit(200);
            status.setUsedToday(12);
            status.setExtensions(List.of("pdf", "docx", "png"));
            panel.showStatus(status);
            assertTrue(panel.noticeLabel().getText().contains("12/200"), panel.noticeLabel().getText());
            assertEquals(List.of("pdf", "docx", "png"), panel.chatPanel().getAllowedExtensions());
            status.setState(AiStatusDTO.NOT_CONFIGURED);
            status.setMessage("Nexora AI chưa được cấu hình trên Server");
            panel.showStatus(status);
            assertEquals("Nexora AI chưa được cấu hình trên Server", panel.subtitleLabel().getText());

            panel.showConversations(List.of(conversation(5, "Lỗi")));
            JPopupMenu menu = panel.conversationMenu(panel.getConversations().get(0));
            assertEquals(List.of("Đổi tên", "Xóa"), List.of(((JMenuItem) menu.getComponent(0)).getText(),
                    ((JMenuItem) menu.getComponent(1)).getText()));
            panel.conversationRemoved(5);
            assertNull(panel.getActiveServerConversation());
            assertTrue(panel.getConversations().isEmpty());
        });
    }

    @Test
    void documentContextGoesWithTheFirstQuestionOnly() throws Exception {
        Recorder actions = new Recorder();
        onEdt(() -> {
            AiAsianPanel panel = new AiAsianPanel();
            panel.enableServerHistory(actions);
            PostAttachmentDTO document = new PostAttachmentDTO();
            document.setId(44);
            document.setOriginalName("slide-tuan-3.pdf");
            panel.openDocumentChat(document);
            assertTrue(panel.subtitleLabel().getText().contains("slide-tuan-3.pdf"));
            panel.chatPanel().setPrompt("Tóm tắt slide");
            panel.chatPanel().sendButton().doClick();
            assertEquals(new AiAsianPanel.ContextSource("post_attachment", 44, "slide-tuan-3.pdf"), actions.sentSource);
        });
    }

    @Test
    void libraryDocumentsCanBeAskedOnlyWithServerHistory() throws Exception {
        Recorder actions = new Recorder();
        onEdt(() -> {
            AiAsianPanel legacy = new AiAsianPanel();
            assertFalse(legacy.openLibraryDocumentChat(5, "Giáo trình"), "Luồng cũ không đọc được thư viện");

            AiAsianPanel panel = new AiAsianPanel();
            panel.enableServerHistory(actions);
            assertTrue(panel.openLibraryDocumentChat(5, "Giáo trình CTDL"));
            assertTrue(panel.subtitleLabel().getText().contains("Giáo trình CTDL"));
            panel.chatPanel().setPrompt("Chương 2 nói gì?");
            panel.chatPanel().sendButton().doClick();
            assertEquals(new AiAsianPanel.ContextSource("document", 5, "Giáo trình CTDL"), actions.sentSource);
        });
    }

    private static <T> T find(java.awt.Container root, Class<T> type) {
        for (java.awt.Component child : root.getComponents()) {
            if (type.isInstance(child)) return type.cast(child);
            if (child instanceof java.awt.Container container) {
                T found = find(container, type);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static List<String> labels(java.awt.Container root) {
        List<String> texts = new ArrayList<>();
        for (java.awt.Component child : root.getComponents()) {
            if (child instanceof javax.swing.JLabel label) texts.add(label.getText());
            if (child instanceof java.awt.Container container) texts.addAll(labels(container));
        }
        return texts;
    }
}
