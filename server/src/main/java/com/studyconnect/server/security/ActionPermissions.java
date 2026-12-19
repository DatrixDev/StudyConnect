package com.studyconnect.server.security;

import com.studyconnect.common.protocol.ActionType;
import com.studyconnect.common.protocol.Permission;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * Quy tắc phân quyền cho từng {@link ActionType}. RequestRouter kiểm tra quy tắc này trước khi gọi
 * handler; handler vẫn kiểm tra quyền sở hữu (chủ bài viết, thành viên nhóm...).
 *
 * <p>Mọi ActionType phải có quy tắc: action mới chưa khai báo bị từ chối (test kiểm tra điều này).</p>
 */
public final class ActionPermissions {

    public enum Kind {
        /** Không cần đăng nhập. */
        PUBLIC,
        /** Cần phiên đăng nhập hợp lệ của tài khoản ACTIVE. */
        AUTHENTICATED,
        /** Cần đăng nhập và có quyền {@link Rule#permission()}. */
        PERMISSION,
        /** Cần đăng nhập; handler kiểm tra quyền theo dữ liệu gửi lên (ví dụ loại cuộc gọi). */
        CONTEXTUAL
    }

    public record Rule(Kind kind, Permission permission) {
        public boolean requiresLogin() {
            return kind != Kind.PUBLIC;
        }
    }

    private static final Rule PUBLIC = new Rule(Kind.PUBLIC, null);
    private static final Rule AUTHENTICATED = new Rule(Kind.AUTHENTICATED, null);
    private static final Rule CONTEXTUAL = new Rule(Kind.CONTEXTUAL, null);
    private static final Map<ActionType, Rule> RULES;

    static {
        EnumMap<ActionType, Rule> rules = new EnumMap<>(ActionType.class);
        // Kết nối, xác thực. LOGOUT, đổi mật khẩu và đọc quyền của mình chỉ cần đăng nhập, không cần quyền riêng.
        put(rules, PUBLIC, ActionType.PING, ActionType.CLIENT_HELLO, ActionType.REGISTER, ActionType.LOGIN,
                ActionType.RESUME_SESSION);
        put(rules, AUTHENTICATED, ActionType.LOGOUT, ActionType.CHANGE_PASSWORD, ActionType.GET_MY_PERMISSIONS);

        // Hồ sơ, theo dõi. Bỏ theo dõi luôn được phép kể cả khi bị hạn chế.
        put(rules, AUTHENTICATED, ActionType.GET_PROFILE, ActionType.SEARCH_USERS, ActionType.GET_ONLINE_USERS,
                ActionType.GET_FOLLOWERS, ActionType.GET_FOLLOWING, ActionType.UNFOLLOW_USER);
        rules.put(ActionType.UPDATE_PROFILE, perm(Permission.PROFILE_UPDATE));
        rules.put(ActionType.FOLLOW_USER, perm(Permission.USER_FOLLOW));

        // Bài viết, bình luận. Xóa của mình luôn được; xóa/sửa của người khác cần CONTENT_MODERATE (handler).
        rules.put(ActionType.CREATE_POST, perm(Permission.POST_CREATE));
        rules.put(ActionType.UPDATE_POST, perm(Permission.POST_UPDATE_OWN));
        rules.put(ActionType.LIKE_POST, perm(Permission.POST_LIKE));
        rules.put(ActionType.CREATE_COMMENT, perm(Permission.COMMENT_CREATE));
        put(rules, AUTHENTICATED, ActionType.GET_POSTS, ActionType.GET_USER_POSTS, ActionType.GET_POST_DETAIL,
                ActionType.DELETE_POST, ActionType.UNLIKE_POST, ActionType.GET_COMMENTS, ActionType.DELETE_COMMENT);

        // Tin nhắn, thông báo. Các action P2P cũ không còn được Server xử lý (trả BAD_REQUEST sau khi đăng nhập).
        rules.put(ActionType.SEND_MESSAGE, perm(Permission.MESSAGE_SEND));
        put(rules, AUTHENTICATED, ActionType.GET_CONVERSATIONS, ActionType.GET_MESSAGE_HISTORY,
                ActionType.GET_MESSAGES, ActionType.MARK_MESSAGE_READ, ActionType.MARK_MESSAGES_READ,
                ActionType.GET_NOTIFICATIONS, ActionType.MARK_NOTIFICATIONS_READ, ActionType.REGISTER_PEER,
                ActionType.UNREGISTER_PEER, ActionType.REQUEST_PEER_INFO, ActionType.SYNC_MESSAGE);

        // Cuộc gọi 1-1: quyền AUDIO_CALL/VIDEO_CALL tùy loại cuộc gọi, handler kiểm tra.
        rules.put(ActionType.REQUEST_CALL, CONTEXTUAL);
        put(rules, AUTHENTICATED, ActionType.ACCEPT_CALL, ActionType.REJECT_CALL, ActionType.END_CALL,
                ActionType.GET_CALL_HISTORY);

        // Nhóm chat và gọi nhóm. Quyền trong nhóm (OWNER/ADMIN/MEMBER) do GroupChatService kiểm tra.
        rules.put(ActionType.GROUP_CREATE, perm(Permission.GROUP_CREATE));
        rules.put(ActionType.GROUP_SEND_MESSAGE, perm(Permission.GROUP_MESSAGE_SEND));
        rules.put(ActionType.GROUP_CALL_START, perm(Permission.GROUP_CALL));
        rules.put(ActionType.GROUP_CALL_JOIN, perm(Permission.GROUP_CALL));
        put(rules, AUTHENTICATED, ActionType.GROUP_LIST, ActionType.GROUP_GET_DETAIL, ActionType.GROUP_RENAME,
                ActionType.GROUP_ADD_MEMBERS, ActionType.GROUP_REMOVE_MEMBER, ActionType.GROUP_LEAVE,
                ActionType.GROUP_TRANSFER_OWNERSHIP, ActionType.GROUP_SET_ROLE, ActionType.GROUP_GET_MESSAGES,
                ActionType.GROUP_MARK_READ, ActionType.GROUP_CALL_DECLINE, ActionType.GROUP_CALL_LEAVE,
                ActionType.GROUP_CALL_END, ActionType.GROUP_CALL_GET_ACTIVE, ActionType.GROUP_CALL_HISTORY,
                ActionType.GROUP_CALL_MEDIA_STATE);

        // Nhóm học tập.
        rules.put(ActionType.STUDY_GROUP_CREATE, perm(Permission.STUDY_GROUP_CREATE));
        rules.put(ActionType.STUDY_GROUP_POST_CREATE, perm(Permission.STUDY_GROUP_POST_CREATE));
        put(rules, AUTHENTICATED, ActionType.STUDY_GROUP_SEARCH, ActionType.STUDY_GROUP_GET,
                ActionType.STUDY_GROUP_UPDATE, ActionType.STUDY_GROUP_JOIN, ActionType.STUDY_GROUP_CANCEL_REQUEST,
                ActionType.STUDY_GROUP_INVITE, ActionType.STUDY_GROUP_DECIDE_REQUEST,
                ActionType.STUDY_GROUP_LIST_REQUESTS, ActionType.STUDY_GROUP_MY_REQUESTS,
                ActionType.STUDY_GROUP_MEMBERS, ActionType.STUDY_GROUP_POSTS, ActionType.STUDY_GROUP_POST_DELETE);

        // Thư viện tài liệu. Tải lên/tải về qua File Server được kiểm tra riêng ở đó.
        rules.put(ActionType.DOCUMENT_UPDATE, perm(Permission.DOCUMENT_UPLOAD));
        rules.put(ActionType.DOCUMENT_REPORT, perm(Permission.CONTENT_REPORT));
        put(rules, AUTHENTICATED, ActionType.DOCUMENT_SEARCH, ActionType.DOCUMENT_GET, ActionType.DOCUMENT_DELETE,
                ActionType.DOCUMENT_MY_STATS, ActionType.DOCUMENT_LEADERBOARD);

        // Nexora AI.
        rules.put(ActionType.AI_RAG_QUERY, perm(Permission.AI_CHAT));
        for (ActionType action : new ActionType[]{ActionType.AI_STATUS, ActionType.AI_CONVERSATION_LIST,
                ActionType.AI_CONVERSATION_GET, ActionType.AI_CONVERSATION_RENAME, ActionType.AI_CONVERSATION_DELETE,
                ActionType.AI_CHAT_SEND, ActionType.AI_CHAT_CANCEL, ActionType.AI_CHAT_RETRY}) {
            rules.put(action, perm(Permission.AI_CHAT));
        }

        // Học tập với Nexora AI: tạo nội dung bằng AI cần quyền tương ứng; xem/làm bài/ôn thẻ/xóa chỉ cần đăng nhập,
        // dịch vụ kiểm tra người dùng là chủ sở hữu. Gợi ý tài liệu cần quyền tải tài liệu của thư viện.
        rules.put(ActionType.SUMMARY_CREATE, perm(Permission.AI_CHAT));
        rules.put(ActionType.QUIZ_GENERATE, perm(Permission.AI_GENERATE_QUIZ));
        rules.put(ActionType.FLASHCARD_GENERATE, perm(Permission.AI_GENERATE_FLASHCARD));
        rules.put(ActionType.RECOMMENDATION_LIST, perm(Permission.DOCUMENT_DOWNLOAD));
        put(rules, AUTHENTICATED, ActionType.LEARNING_STATUS, ActionType.LEARNING_CANCEL, ActionType.LEARNING_STATS,
                ActionType.LEARNING_PREFERENCES_GET, ActionType.LEARNING_PREFERENCES_UPDATE, ActionType.SUMMARY_LIST,
                ActionType.SUMMARY_GET, ActionType.SUMMARY_DELETE, ActionType.QUIZ_LIST, ActionType.QUIZ_GET,
                ActionType.QUIZ_RENAME, ActionType.QUIZ_DELETE, ActionType.QUIZ_ATTEMPT_START,
                ActionType.QUIZ_ATTEMPT_ANSWER, ActionType.QUIZ_ATTEMPT_SUBMIT, ActionType.QUIZ_ATTEMPT_GET,
                ActionType.QUIZ_ATTEMPT_LIST, ActionType.FLASHCARD_DECK_CREATE, ActionType.FLASHCARD_DECK_LIST,
                ActionType.FLASHCARD_DECK_GET, ActionType.FLASHCARD_DECK_RENAME, ActionType.FLASHCARD_DECK_DELETE,
                ActionType.FLASHCARD_CARD_SAVE, ActionType.FLASHCARD_CARD_DELETE, ActionType.FLASHCARD_REVIEW);

        // Báo cáo vi phạm và Moderator Center. Hạn chế vô thời hạn cần thêm USER_LOCK (ModerationService).
        rules.put(ActionType.CONTENT_REPORT, perm(Permission.CONTENT_REPORT));
        rules.put(ActionType.MODERATION_REPORTS, perm(Permission.REPORT_VIEW));
        rules.put(ActionType.MODERATION_REPORT_UPDATE, perm(Permission.REPORT_HANDLE));
        rules.put(ActionType.MODERATION_SET_CONTENT_STATUS, perm(Permission.CONTENT_MODERATE));
        rules.put(ActionType.MODERATION_WARN_USER, perm(Permission.USER_WARN));
        rules.put(ActionType.MODERATION_RESTRICT_USER, perm(Permission.USER_RESTRICT));
        rules.put(ActionType.MODERATION_LIFT_RESTRICTION, perm(Permission.USER_RESTRICT));
        rules.put(ActionType.MODERATION_RESTRICTIONS, perm(Permission.MODERATION_HISTORY_VIEW));
        rules.put(ActionType.MODERATION_HISTORY, perm(Permission.MODERATION_HISTORY_VIEW));
        // Nexora gợi ý kiểm duyệt: chỉ đọc bằng chứng và đề xuất, không tự xử lý.
        rules.put(ActionType.MODERATION_AI_ANALYZE, perm(Permission.REPORT_HANDLE));
        rules.put(ActionType.MODERATION_AI_REVIEWS, perm(Permission.REPORT_VIEW));

        RULES = Collections.unmodifiableMap(rules);
    }

    private ActionPermissions() {
    }

    /** Quy tắc của action; null nếu action chưa được khai báo (RequestRouter từ chối). */
    public static Rule ruleFor(ActionType action) {
        return action == null ? null : RULES.get(action);
    }

    public static Map<ActionType, Rule> all() {
        return RULES;
    }

    private static Rule perm(Permission permission) {
        return new Rule(Kind.PERMISSION, permission);
    }

    private static void put(Map<ActionType, Rule> rules, Rule rule, ActionType... actions) {
        for (ActionType action : actions) {
            if (rules.put(action, rule) != null) {
                throw new IllegalStateException("Action được khai báo hai lần: " + action);
            }
        }
    }
}
