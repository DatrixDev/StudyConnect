package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Dữ liệu cho các action học tập với Nexora AI của protocol v3 (Giai đoạn 5): SUMMARY_*, QUIZ_*, FLASHCARD_*,
 * RECOMMENDATION_LIST, LEARNING_*. Mỗi action chỉ đọc các trường cần thiết; Server tự kiểm tra quyền sở hữu và
 * quyền với tài liệu cho mọi mã được gửi lên.
 */
public class LearningCommandDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String SOURCE_DOCUMENT = AiCommandDTO.SOURCE_DOCUMENT;
    public static final String SOURCE_AI_ATTACHMENT = AiCommandDTO.SOURCE_AI_ATTACHMENT;
    public static final String SOURCE_POST_ATTACHMENT = AiCommandDTO.SOURCE_POST_ATTACHMENT;
    /** Nội dung một cuộc hội thoại Nexora của chính người dùng. */
    public static final String SOURCE_CONVERSATION = "conversation";

    public static final String KIND_SUMMARY = "SUMMARY";
    public static final String KIND_QUIZ = "QUIZ";
    public static final String KIND_FLASHCARD = "FLASHCARD";
    public static final String KIND_RECOMMENDATION = "RECOMMENDATION";

    public static final String SUMMARY_SHORT = "SHORT";
    public static final String SUMMARY_DETAILED = "DETAILED";
    public static final String SUMMARY_CHAPTERS = "CHAPTERS";
    public static final String SUMMARY_PAGES = "PAGES";
    public static final String SUMMARY_KEY_POINTS = "KEY_POINTS";
    public static final String SUMMARY_KEYWORDS = "KEYWORDS";
    public static final String SUMMARY_FORMULAS = "FORMULAS";
    public static final String SUMMARY_OUTLINE = "OUTLINE";

    public static final String DIFFICULTY_EASY = "EASY";
    public static final String DIFFICULTY_MEDIUM = "MEDIUM";
    public static final String DIFFICULTY_HARD = "HARD";
    public static final String DIFFICULTY_MIXED = "MIXED";

    public static final String CARDS_DOCUMENT = "DOCUMENT";
    public static final String CARDS_TOPIC = "TOPIC";
    public static final String CARDS_CONVERSATION = "CONVERSATION";
    public static final String CARDS_VOCABULARY = "VOCABULARY";
    public static final String CARDS_FORMULA = "FORMULA";
    public static final String CARDS_PROGRAMMING = "PROGRAMMING";

    /** Luyện tập: nộp từng câu thì biết đúng/sai và lời giải ngay. */
    public static final String QUIZ_PRACTICE = "PRACTICE";
    /** Kiểm tra: Server không gửi đáp án cho tới khi nộp bài. */
    public static final String QUIZ_EXAM = "EXAM";

    public static final String REVIEW_REMEMBERED = "REMEMBERED";
    public static final String REVIEW_FORGOT = "FORGOT";

    public static final int MIN_QUESTIONS = 3;
    public static final int MAX_QUESTIONS = 30;
    public static final int MIN_CARDS = 3;
    public static final int MAX_CARDS = 50;
    public static final int MAX_TOPIC_LENGTH = 200;
    public static final int MAX_SCOPE_LENGTH = 300;
    public static final int MAX_TITLE_LENGTH = 120;
    public static final int MAX_FRONT_LENGTH = 500;
    public static final int MAX_BACK_LENGTH = 2000;
    public static final int MAX_INTERESTS_LENGTH = 300;
    public static final int MAX_PAGE_SIZE = 100;

    private static final Map<String, String> SUMMARY_MODES = new LinkedHashMap<>();
    private static final Map<String, String> DIFFICULTIES = new LinkedHashMap<>();
    private static final Map<String, String> CARD_KINDS = new LinkedHashMap<>();
    private static final Map<String, String> LANGUAGES = new LinkedHashMap<>();

    static {
        SUMMARY_MODES.put(SUMMARY_SHORT, "Tóm tắt ngắn");
        SUMMARY_MODES.put(SUMMARY_DETAILED, "Tóm tắt chi tiết");
        SUMMARY_MODES.put(SUMMARY_CHAPTERS, "Tóm tắt theo chương");
        SUMMARY_MODES.put(SUMMARY_PAGES, "Tóm tắt theo trang");
        SUMMARY_MODES.put(SUMMARY_KEY_POINTS, "Các ý chính");
        SUMMARY_MODES.put(SUMMARY_KEYWORDS, "Từ khóa");
        SUMMARY_MODES.put(SUMMARY_FORMULAS, "Công thức");
        SUMMARY_MODES.put(SUMMARY_OUTLINE, "Đề cương ôn tập");
        DIFFICULTIES.put(DIFFICULTY_EASY, "Dễ");
        DIFFICULTIES.put(DIFFICULTY_MEDIUM, "Trung bình");
        DIFFICULTIES.put(DIFFICULTY_HARD, "Khó");
        DIFFICULTIES.put(DIFFICULTY_MIXED, "Nhiều mức");
        CARD_KINDS.put(CARDS_DOCUMENT, "Kiến thức trong tài liệu");
        CARD_KINDS.put(CARDS_TOPIC, "Theo chủ đề");
        CARD_KINDS.put(CARDS_CONVERSATION, "Từ cuộc hội thoại Nexora");
        CARD_KINDS.put(CARDS_VOCABULARY, "Từ vựng");
        CARD_KINDS.put(CARDS_FORMULA, "Công thức");
        CARD_KINDS.put(CARDS_PROGRAMMING, "Kiến thức lập trình");
        LANGUAGES.put("vi", "Tiếng Việt");
        LANGUAGES.put("en", "English");
        LANGUAGES.put("ja", "日本語");
    }

    /** Loại nội dung khi hủy yêu cầu: SUMMARY, QUIZ hoặc FLASHCARD. */
    private String kind;
    private Long id;
    private Long cardId;
    private Long questionId;
    private Integer selectedIndex;
    private String sourceType;
    private Long sourceId;
    private String topic;
    private String scope;
    private Integer pageFrom;
    private Integer pageTo;
    private String mode;
    private String difficulty;
    private String language;
    private Integer count;
    private String cardKind;
    private String title;
    private String quizMode;
    private String result;
    private String front;
    private String back;
    private Boolean useHistory;
    private String interests;
    private String query;
    private Boolean dueOnly;
    private int offset;
    private int limit;

    public static List<String> summaryModes() { return List.copyOf(SUMMARY_MODES.keySet()); }
    public static List<String> difficulties() { return List.copyOf(DIFFICULTIES.keySet()); }
    public static List<String> cardKinds() { return List.copyOf(CARD_KINDS.keySet()); }
    public static List<String> languages() { return List.copyOf(LANGUAGES.keySet()); }

    public static boolean isSummaryMode(String value) { return value != null && SUMMARY_MODES.containsKey(value); }
    public static boolean isDifficulty(String value) { return value != null && DIFFICULTIES.containsKey(value); }
    public static boolean isCardKind(String value) { return value != null && CARD_KINDS.containsKey(value); }
    public static boolean isLanguage(String value) { return value != null && LANGUAGES.containsKey(value); }

    public static boolean isFileSource(String value) {
        return SOURCE_DOCUMENT.equals(value) || SOURCE_AI_ATTACHMENT.equals(value) || SOURCE_POST_ATTACHMENT.equals(value);
    }

    public static String summaryModeLabel(String value) { return label(SUMMARY_MODES, value); }
    public static String difficultyLabel(String value) { return label(DIFFICULTIES, value); }
    public static String cardKindLabel(String value) { return label(CARD_KINDS, value); }
    public static String languageLabel(String value) { return label(LANGUAGES, value); }

    private static String label(Map<String, String> labels, String value) {
        return value == null ? "" : labels.getOrDefault(value, value);
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getCardId() { return cardId; }
    public void setCardId(Long cardId) { this.cardId = cardId; }
    public Long getQuestionId() { return questionId; }
    public void setQuestionId(Long questionId) { this.questionId = questionId; }
    public Integer getSelectedIndex() { return selectedIndex; }
    public void setSelectedIndex(Integer selectedIndex) { this.selectedIndex = selectedIndex; }
    public String getSourceType() { return sourceType; }
    public void setSourceType(String sourceType) { this.sourceType = sourceType; }
    public Long getSourceId() { return sourceId; }
    public void setSourceId(Long sourceId) { this.sourceId = sourceId; }
    public String getTopic() { return topic; }
    public void setTopic(String topic) { this.topic = topic; }
    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = scope; }
    public Integer getPageFrom() { return pageFrom; }
    public void setPageFrom(Integer pageFrom) { this.pageFrom = pageFrom; }
    public Integer getPageTo() { return pageTo; }
    public void setPageTo(Integer pageTo) { this.pageTo = pageTo; }
    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }
    public String getDifficulty() { return difficulty; }
    public void setDifficulty(String difficulty) { this.difficulty = difficulty; }
    public String getLanguage() { return language; }
    public void setLanguage(String language) { this.language = language; }
    public Integer getCount() { return count; }
    public void setCount(Integer count) { this.count = count; }
    public String getCardKind() { return cardKind; }
    public void setCardKind(String cardKind) { this.cardKind = cardKind; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getQuizMode() { return quizMode; }
    public void setQuizMode(String quizMode) { this.quizMode = quizMode; }
    public String getResult() { return result; }
    public void setResult(String result) { this.result = result; }
    public String getFront() { return front; }
    public void setFront(String front) { this.front = front; }
    public String getBack() { return back; }
    public void setBack(String back) { this.back = back; }
    public Boolean getUseHistory() { return useHistory; }
    public void setUseHistory(Boolean useHistory) { this.useHistory = useHistory; }
    public String getInterests() { return interests; }
    public void setInterests(String interests) { this.interests = interests; }
    public String getQuery() { return query; }
    public void setQuery(String query) { this.query = query; }
    public Boolean getDueOnly() { return dueOnly; }
    public void setDueOnly(Boolean dueOnly) { this.dueOnly = dueOnly; }
    public String getKind() { return kind; }
    public void setKind(String kind) { this.kind = kind; }
    public int getOffset() { return offset; }
    public void setOffset(int offset) { this.offset = offset; }
    public int getLimit() { return limit; }
    public void setLimit(int limit) { this.limit = limit; }
}
