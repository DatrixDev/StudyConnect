package com.studyconnect.server.service.learning;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.studyconnect.common.dto.AiJobEventDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.LearningCommandDTO;
import com.studyconnect.common.dto.LearningEventDTO;
import com.studyconnect.common.dto.RecommendationDTO;
import com.studyconnect.server.model.dao.AiJobStore;
import com.studyconnect.server.model.dao.LearningStore;
import com.studyconnect.server.security.AiRequestGrants;
import com.studyconnect.server.service.ai.AiException;
import com.studyconnect.server.service.ai.AiGateway;
import com.studyconnect.server.service.ai.AiSettings;
import com.studyconnect.server.service.ai.CircuitBreaker;

import java.sql.SQLException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Gợi ý tài liệu thư viện.
 *
 * <ul>
 *   <li>Phần thống kê (cùng môn, đúng chủ đề quan tâm, được tải nhiều, mới đăng) tính bằng dữ liệu SQL qua
 *       {@link DocumentSource}, đúng quy tắc hiển thị của thư viện; không dùng AI cho các phép đếm này.</li>
 *   <li>Phần ngữ nghĩa: hồ sơ quan tâm (chủ đề người dùng nhập; tên/môn tài liệu đã xem và chủ đề đã học chỉ khi người
 *       dùng bật "dùng lịch sử") được gửi tới workflow gợi ý để tìm trong Qdrant; tính ở nền, lưu trong bộ nhớ 30 phút,
 *       xong thì gửi LEARNING_UPDATED.</li>
 *   <li>Mọi tài liệu trả về đều được kiểm tra quyền xem lại tại Server; tài liệu của chính người dùng và tài liệu đã
 *       xem/tải bị loại.</li>
 * </ul>
 */
public final class RecommendationService {
    public static final int LIMIT = 20;
    static final long SEMANTIC_TTL_MILLIS = 30 * 60_000L;
    static final long FAILURE_RETRY_MILLIS = 5 * 60_000L;
    static final int PROFILE_CHARS = 2_000;
    static final int MAX_INTERESTS = 8;
    static final int HISTORY_DOCUMENTS = 15;
    static final int SEMANTIC_LIMIT = 40;
    static final long NEW_DOCUMENT_MILLIS = 14L * 86_400_000L;

    /** Truy vấn thư viện theo đúng quyền xem của người dùng. */
    public interface DocumentSource {
        List<DocumentDTO> search(long userId, String subject, String query, int limit) throws SQLException;

        Optional<DocumentDTO> visible(long userId, long documentId) throws SQLException;
    }

    record Profile(List<String> interests, List<String> subjects, List<DocumentDTO> history, List<String> topics,
                   String text) {
    }

    private record Semantic(String profileKey, long at, Map<Long, Double> scores, boolean failed) {
    }

    private static final class Candidate {
        final DocumentDTO document;
        double semantic;
        double subject;
        double interest;
        String subjectName;
        String interestName;

        Candidate(DocumentDTO document) {
            this.document = document;
        }
    }

    private final LearningStore store;
    private final DocumentSource documents;
    private final LearningSettings settings;
    private final AiSettings ai;
    private final AiGateway gateway;
    private final AiJobStore jobs;
    private final AiRequestGrants grants;
    private final Clock clock;
    private final Map<Long, Semantic> cache = new ConcurrentHashMap<>();
    private final Set<Long> pending = ConcurrentHashMap.newKeySet();
    private volatile LearningGenerator.EventSink events = (userId, event) -> { };

    public RecommendationService(LearningStore store, DocumentSource documents, LearningSettings settings, AiSettings ai,
                                 AiGateway gateway, AiJobStore jobs, AiRequestGrants grants, Clock clock) {
        this.store = store;
        this.documents = documents;
        this.settings = settings;
        this.ai = ai;
        this.gateway = gateway;
        this.jobs = jobs;
        this.grants = grants;
        this.clock = clock;
    }

    public void setEventSink(LearningGenerator.EventSink sink) {
        this.events = sink == null ? (userId, event) -> { } : sink;
    }

    public LearningCommandDTO preferences(long userId) throws SQLException {
        LearningStore.Preferences preferences = store.preferences(userId);
        LearningCommandDTO dto = new LearningCommandDTO();
        dto.setUseHistory(preferences.useHistory());
        dto.setInterests(preferences.interests());
        return dto;
    }

    public LearningCommandDTO updatePreferences(long userId, LearningCommandDTO command) throws SQLException {
        if (command == null) throw new IllegalArgumentException("Thiếu tùy chọn gợi ý");
        String interests = LearningGenerator.optionalText(command.getInterests(), LearningCommandDTO.MAX_INTERESTS_LENGTH,
                "Chủ đề quan tâm");
        store.savePreferences(userId, new LearningStore.Preferences(Boolean.TRUE.equals(command.getUseHistory()),
                interests));
        cache.remove(userId);
        return preferences(userId);
    }

    public RecommendationDTO list(long userId) throws SQLException {
        LearningStore.Preferences preferences = store.preferences(userId);
        Profile profile = profile(userId, preferences);
        Set<Long> excluded = new HashSet<>();
        for (DocumentDTO document : profile.history()) excluded.add(document.getId());

        Map<Long, Candidate> candidates = new LinkedHashMap<>();
        for (String subject : profile.subjects()) {
            for (DocumentDTO document : documents.search(userId, subject, null, 30)) {
                Candidate candidate = candidate(candidates, document, userId, excluded);
                if (candidate != null && candidate.subject == 0) {
                    candidate.subject = 1;
                    candidate.subjectName = subject;
                }
            }
        }
        for (String interest : profile.interests()) {
            for (DocumentDTO document : documents.search(userId, null, interest, 30)) {
                Candidate candidate = candidate(candidates, document, userId, excluded);
                if (candidate != null && candidate.interest == 0) {
                    candidate.interest = 1;
                    candidate.interestName = interest;
                }
            }
        }
        for (DocumentDTO document : documents.search(userId, null, null, 100)) {
            candidate(candidates, document, userId, excluded);
        }

        RecommendationDTO result = new RecommendationDTO();
        result.setUseHistory(preferences.useHistory());
        result.setInterests(preferences.interests());
        result.setGeneratedAt(clock.millis());
        Semantic semantic = semanticState(userId, profile, excluded, result);
        if (semantic != null && !semantic.failed()) {
            for (Map.Entry<Long, Double> entry : semantic.scores().entrySet()) {
                Candidate candidate = candidates.get(entry.getKey());
                if (candidate == null) {
                    Optional<DocumentDTO> document = documents.visible(userId, entry.getKey());
                    if (document.isEmpty()) continue;
                    candidate = candidate(candidates, document.get(), userId, excluded);
                }
                if (candidate != null) candidate.semantic = entry.getValue();
            }
        }
        result.setItems(rank(candidates.values()));
        return result;
    }

    private Candidate candidate(Map<Long, Candidate> candidates, DocumentDTO document, long userId, Set<Long> excluded) {
        if (document == null || !DocumentDTO.ACTIVE.equals(document.getStatus())) return null;
        if (document.getUploaderId() == userId || excluded.contains(document.getId())) return null;
        return candidates.computeIfAbsent(document.getId(), id -> new Candidate(document));
    }

    private List<RecommendationDTO.Item> rank(java.util.Collection<Candidate> candidates) {
        long maxDownloads = 0;
        for (Candidate candidate : candidates) maxDownloads = Math.max(maxDownloads, candidate.document.getDownloadCount());
        long now = clock.millis();
        List<RecommendationDTO.Item> items = new ArrayList<>();
        for (Candidate candidate : candidates) {
            DocumentDTO document = candidate.document;
            double popularity = maxDownloads <= 0 ? 0
                    : Math.log1p(document.getDownloadCount()) / Math.log1p(maxDownloads);
            boolean fresh = document.getCreatedAt() > 0 && now - document.getCreatedAt() <= NEW_DOCUMENT_MILLIS;
            double[] parts = {0.55 * candidate.semantic, 0.2 * candidate.subject, 0.2 * candidate.interest,
                    0.15 * popularity, fresh ? 0.05 : 0};
            double score = 0;
            int best = -1;
            for (int index = 0; index < parts.length; index++) {
                score += parts[index];
                if (parts[index] > 0 && (best < 0 || parts[index] > parts[best])) best = index;
            }
            RecommendationDTO.Item item = new RecommendationDTO.Item();
            item.setDocumentId(document.getId());
            item.setTitle(document.getTitle());
            item.setSubject(document.getSubject());
            item.setFileType(document.getExtension());
            item.setOwnerName(document.getUploaderName());
            item.setDownloads(document.getDownloadCount());
            item.setScore(Math.round(score * 1000) / 1000.0);
            switch (best) {
                case 0 -> reason(item, RecommendationDTO.REASON_SIMILAR, "Nội dung gần với tài liệu và chủ đề bạn quan tâm");
                case 1 -> reason(item, RecommendationDTO.REASON_SUBJECT, "Cùng môn " + candidate.subjectName
                        + " với tài liệu bạn đã xem");
                case 2 -> reason(item, RecommendationDTO.REASON_INTEREST, "Liên quan đến “" + candidate.interestName + "”");
                case 3 -> reason(item, RecommendationDTO.REASON_POPULAR, "Được tải nhiều (" + document.getDownloadCount()
                        + " lượt)");
                case 4 -> reason(item, RecommendationDTO.REASON_NEW, "Mới được chia sẻ");
                default -> reason(item, RecommendationDTO.REASON_NEW, "Tài liệu trong thư viện");
            }
            items.add(item);
        }
        items.sort(Comparator.comparingDouble(RecommendationDTO.Item::getScore).reversed()
                .thenComparing(Comparator.comparingLong(RecommendationDTO.Item::getDownloads).reversed())
                .thenComparing(Comparator.comparingLong(RecommendationDTO.Item::getDocumentId).reversed()));
        return items.size() > LIMIT ? new ArrayList<>(items.subList(0, LIMIT)) : items;
    }

    private static void reason(RecommendationDTO.Item item, String reason, String text) {
        item.setReason(reason);
        item.setReasonText(text);
    }

    Profile profile(long userId, LearningStore.Preferences preferences) throws SQLException {
        List<String> interests = new ArrayList<>();
        if (preferences.interests() != null) {
            for (String part : preferences.interests().split("[,;\\n]")) {
                String value = part.strip();
                if (!value.isEmpty() && interests.size() < MAX_INTERESTS && !interests.contains(value)) interests.add(value);
            }
        }
        List<DocumentDTO> history = new ArrayList<>();
        List<String> topics = new ArrayList<>();
        Set<String> subjects = new LinkedHashSet<>();
        if (preferences.useHistory()) {
            for (Long id : store.recentDocuments(userId, HISTORY_DOCUMENTS)) {
                documents.visible(userId, id).ifPresent(history::add);
            }
            for (DocumentDTO document : history) {
                if (document.getSubject() != null && !document.getSubject().isBlank() && subjects.size() < 5) {
                    subjects.add(document.getSubject().strip());
                }
            }
            for (String topic : store.recentTopics(userId, 8)) {
                if (topic != null && !topic.isBlank() && !topics.contains(topic.strip())) topics.add(topic.strip());
            }
        }
        StringBuilder text = new StringBuilder();
        append(text, interests);
        append(text, subjects);
        for (DocumentDTO document : history) append(text, List.of(document.getTitle()));
        append(text, topics);
        String profile = text.length() > PROFILE_CHARS ? text.substring(0, PROFILE_CHARS) : text.toString();
        return new Profile(interests, new ArrayList<>(subjects), history, topics, profile.strip());
    }

    private static void append(StringBuilder text, java.util.Collection<String> values) {
        for (String value : values) {
            if (value == null || value.isBlank()) continue;
            if (!text.isEmpty()) text.append("; ");
            text.append(value.strip());
        }
    }

    /** Trạng thái phần gợi ý ngữ nghĩa; gửi yêu cầu mới khi cần. Trả về kết quả đang có trong bộ nhớ (nếu hợp lệ). */
    private Semantic semanticState(long userId, Profile profile, Set<Long> excluded, RecommendationDTO result) {
        if (!settings.recommendConfigured()) {
            result.setSemanticState(RecommendationDTO.SEMANTIC_OFF);
            result.setMessage("Gợi ý theo nội dung chưa được bật trên Server; đang gợi ý theo môn học, chủ đề và mức độ phổ biến.");
            return null;
        }
        if (profile.text().isBlank()) {
            result.setSemanticState(RecommendationDTO.SEMANTIC_OFF);
            result.setMessage("Nhập chủ đề quan tâm hoặc cho phép dùng lịch sử xem tài liệu để có gợi ý theo nội dung.");
            return null;
        }
        String key = profile.text().toLowerCase(Locale.ROOT);
        Semantic cached = cache.get(userId);
        long now = clock.millis();
        if (cached != null && cached.profileKey().equals(key)) {
            if (!cached.failed() && now - cached.at() < SEMANTIC_TTL_MILLIS) {
                result.setSemanticState(RecommendationDTO.SEMANTIC_READY);
                return cached;
            }
            if (cached.failed() && now - cached.at() < FAILURE_RETRY_MILLIS) {
                result.setSemanticState(RecommendationDTO.SEMANTIC_UNAVAILABLE);
                result.setMessage("Máy AI chưa phản hồi; tạm gợi ý theo môn học, chủ đề và mức độ phổ biến.");
                return null;
            }
        }
        if (pending.contains(userId)) {
            result.setSemanticState(RecommendationDTO.SEMANTIC_PENDING);
            result.setMessage("Đang tìm thêm tài liệu có nội dung liên quan…");
            return cached != null && !cached.failed() && cached.profileKey().equals(key) ? cached : null;
        }
        CircuitBreaker breaker = gateway.breaker(AiGateway.Target.RECOMMEND);
        if (breaker.state() == CircuitBreaker.State.OPEN) {
            result.setSemanticState(RecommendationDTO.SEMANTIC_UNAVAILABLE);
            result.setMessage("Máy AI đang tạm ngưng; tạm gợi ý theo môn học, chủ đề và mức độ phổ biến.");
            return null;
        }
        try {
            submit(userId, key, profile.text(), excluded);
            result.setSemanticState(RecommendationDTO.SEMANTIC_PENDING);
            result.setMessage("Đang tìm thêm tài liệu có nội dung liên quan…");
        } catch (SQLException | AiException exception) {
            result.setSemanticState(RecommendationDTO.SEMANTIC_UNAVAILABLE);
            result.setMessage("Không gửi được yêu cầu gợi ý theo nội dung; tạm gợi ý theo môn học, chủ đề và mức độ phổ biến.");
        }
        return null;
    }

    private void submit(long userId, String key, String profileText, Set<Long> excluded)
            throws SQLException, AiException {
        if (!pending.add(userId)) return;
        String correlationId = UUID.randomUUID().toString();
        long jobId;
        try {
            jobId = jobs.create(new AiJobStore.NewJob(correlationId, userId, AiJobStore.KIND_RECOMMEND, null, null,
                    "recommendation", null));
        } catch (SQLException exception) {
            pending.remove(userId);
            throw exception;
        }
        String grant = grants.issue(userId, AiRequestGrants.Scope.open(),
                settings.grantBudget(settings.recommendTimeout(), ai.maxRetries()).toMillis()).token();
        JsonObject payload = new JsonObject();
        payload.addProperty("version", 3);
        payload.addProperty("correlationId", correlationId);
        payload.addProperty("kind", "recommend");
        payload.addProperty("grantToken", grant);
        payload.addProperty("profile", profileText);
        JsonArray exclude = new JsonArray();
        excluded.stream().limit(200).forEach(exclude::add);
        payload.add("exclude", exclude);
        payload.addProperty("limit", SEMANTIC_LIMIT);
        AiGateway.Job job = new AiGateway.Job() {
            private volatile Map<Long, Double> scores = Map.of();

            @Override
            public void started() {
                try {
                    jobs.markRunning(jobId);
                } catch (SQLException exception) {
                    System.err.println("[NEXORA] Không ghi được trạng thái gợi ý #" + jobId + ": " + exception.getMessage());
                }
            }

            @Override
            public void run(AiGateway.Call call) throws AiException {
                scores = parse(call.post(AiGateway.Target.RECOMMEND, settings.recommendUrl(), payload,
                        settings.recommendTimeout()));
            }

            @Override
            public void finished(AiGateway.Outcome outcome) {
                grants.revoke(grant);
                pending.remove(userId);
                boolean ok = outcome.status() == AiGateway.Status.COMPLETED;
                cache.put(userId, new Semantic(key, clock.millis(), ok ? scores : Map.of(), !ok));
                try {
                    jobs.finish(jobId, outcome.status().name(), outcome.attempts(),
                            outcome.error() == null ? null : outcome.error().code().name(),
                            outcome.error() == null ? null : outcome.error().getMessage(), outcome.latencyMs());
                } catch (SQLException exception) {
                    System.err.println("[NEXORA] Không lưu được kết quả gợi ý #" + jobId + ": " + exception.getMessage());
                }
                try {
                    events.publish(userId, new LearningEventDTO(LearningCommandDTO.KIND_RECOMMENDATION, 0, jobId,
                            ok ? AiJobEventDTO.COMPLETED : outcome.status().name(), null));
                } catch (RuntimeException exception) {
                    System.err.println("[NEXORA] Không gửi được sự kiện gợi ý: " + exception.getMessage());
                }
            }
        };
        try {
            gateway.submit(AiGateway.Lane.BACKGROUND, null, correlationId, job);
        } catch (AiException busy) {
            job.finished(new AiGateway.Outcome(AiGateway.Status.FAILED, busy, 0, 0));
            throw busy;
        }
    }

    /** {"documents": [{"id": 12, "score": 0.81}, ...]} — chỉ giữ mã hợp lệ, điểm trong [0, 1]. */
    static Map<Long, Double> parse(JsonObject response) throws AiException {
        LearningContentValidator.requireSuccess(response);
        JsonElement element = response.get("documents");
        if (element == null || !element.isJsonArray()) {
            throw new AiException(AiException.Code.BAD_RESPONSE, "Workflow không trả về danh sách tài liệu");
        }
        Map<Long, Double> scores = new HashMap<>();
        for (JsonElement item : element.getAsJsonArray()) {
            if (!item.isJsonObject() || scores.size() >= SEMANTIC_LIMIT) continue;
            JsonObject object = item.getAsJsonObject();
            try {
                long id = object.get("id").getAsLong();
                double score = object.get("score").getAsDouble();
                if (id > 0 && Double.isFinite(score)) scores.merge(id, Math.max(0, Math.min(1, score)), Math::max);
            } catch (RuntimeException invalid) {
                // Bỏ mục sai định dạng.
            }
        }
        return scores;
    }
}
