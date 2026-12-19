package com.studyconnect.server.model.dao;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/** Bản trong bộ nhớ của {@link AiConversationStore}, cùng quy tắc với AiConversationDAO. */
public class InMemoryAiConversationStore implements AiConversationStore {
    private final Map<Long, Conversation> conversations = new LinkedHashMap<>();
    private final Map<Long, Message> messages = new LinkedHashMap<>();
    private final AtomicLong conversationIds = new AtomicLong();
    private final AtomicLong messageIds = new AtomicLong();
    private final AtomicLong tick = new AtomicLong(1_700_000_000_000L);
    private LongSupplier clock = tick::incrementAndGet;

    public void setClock(LongSupplier clock) {
        this.clock = clock;
    }

    @Override
    public synchronized Conversation create(long userId, String title, String contextType, Long contextId,
                                            String contextName) {
        long now = clock.getAsLong();
        Conversation conversation = new Conversation(conversationIds.incrementAndGet(), userId, title, contextType,
                contextId, contextName, 0, null, now, now);
        conversations.put(conversation.id(), conversation);
        return conversation;
    }

    @Override
    public synchronized Optional<Conversation> find(long id) {
        return Optional.ofNullable(conversations.get(id));
    }

    @Override
    public synchronized List<Conversation> list(long userId, String query, int offset, int limit) {
        String filter = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        return conversations.values().stream()
                .filter(c -> c.userId() == userId)
                .filter(c -> filter.isEmpty() || c.title().toLowerCase(Locale.ROOT).contains(filter))
                .sorted(Comparator.comparingLong(Conversation::updatedAt).reversed()
                        .thenComparing(Comparator.comparingLong(Conversation::id).reversed()))
                .skip(Math.max(0, offset)).limit(limit).toList();
    }

    @Override
    public synchronized boolean rename(long id, long userId, String title) {
        Conversation c = conversations.get(id);
        if (c == null || c.userId() != userId) return false;
        conversations.put(id, new Conversation(c.id(), c.userId(), title, c.contextType(), c.contextId(),
                c.contextName(), c.messageCount(), c.lastPreview(), c.createdAt(), c.updatedAt()));
        return true;
    }

    @Override
    public synchronized boolean delete(long id, long userId) {
        Conversation c = conversations.get(id);
        if (c == null || c.userId() != userId) return false;
        conversations.remove(id);
        messages.values().removeIf(m -> m.conversationId() == id);
        return true;
    }

    @Override
    public synchronized void setContext(long conversationId, String type, Long id, String name) {
        Conversation c = conversations.get(conversationId);
        if (c == null) return;
        conversations.put(conversationId, new Conversation(c.id(), c.userId(), c.title(), type, id, name,
                c.messageCount(), c.lastPreview(), c.createdAt(), c.updatedAt()));
    }

    @Override
    public synchronized Message addMessage(NewMessage m) {
        long now = clock.getAsLong();
        Message message = new Message(messageIds.incrementAndGet(), m.conversationId(), m.role(), m.content(),
                m.status(), null, null, null, null, m.attachmentType(), m.attachmentId(), m.attachmentName(), null,
                null, now, null);
        messages.put(message.id(), message);
        Conversation c = conversations.get(m.conversationId());
        String preview = AiConversationDAO.preview(m.content());
        conversations.put(c.id(), new Conversation(c.id(), c.userId(), c.title(), c.contextType(), c.contextId(),
                c.contextName(), c.messageCount() + 1, preview == null ? c.lastPreview() : preview, c.createdAt(), now));
        return message;
    }

    @Override
    public synchronized void setMessageJob(long messageId, long jobId) {
        Message m = messages.get(messageId);
        messages.put(messageId, copy(m, m.status(), m.content(), jobId, m.analysis(), m.model(), m.sourcesJson(),
                m.errorMessage(), m.latencyMs(), m.completedAt()));
    }

    @Override
    public synchronized boolean complete(long messageId, Completion completion) {
        Message m = messages.get(messageId);
        if (m == null || !"PENDING".equals(m.status())) return false;
        long now = clock.getAsLong();
        messages.put(messageId, copy(m, completion.status(), completion.content() == null ? "" : completion.content(),
                m.jobId(), completion.analysis(), completion.model(), completion.sourcesJson(),
                completion.errorMessage(), completion.latencyMs(), now));
        if (completion.content() != null && !completion.content().isBlank()) {
            Conversation c = conversations.get(m.conversationId());
            if (c != null) {
                conversations.put(c.id(), new Conversation(c.id(), c.userId(), c.title(), c.contextType(),
                        c.contextId(), c.contextName(), c.messageCount(), AiConversationDAO.preview(completion.content()),
                        c.createdAt(), now));
            }
        }
        return true;
    }

    @Override
    public synchronized boolean reset(long messageId, long jobId) {
        Message m = messages.get(messageId);
        if (m == null || "PENDING".equals(m.status())) return false;
        messages.put(messageId, copy(m, "PENDING", "", jobId, null, null, null, null, null, null));
        return true;
    }

    @Override
    public synchronized Optional<Message> findMessage(long id) {
        return Optional.ofNullable(messages.get(id));
    }

    @Override
    public synchronized List<Message> messages(long conversationId, int limit) {
        List<Message> all = messages.values().stream().filter(m -> m.conversationId() == conversationId).toList();
        return new ArrayList<>(all.subList(Math.max(0, all.size() - limit), all.size()));
    }

    @Override
    public synchronized int failPending(String reason, long createdBeforeMillis) {
        int count = 0;
        for (Message m : new ArrayList<>(messages.values())) {
            if ("PENDING".equals(m.status()) && m.createdAt() < createdBeforeMillis) {
                messages.put(m.id(), copy(m, "FAILED", m.content(), m.jobId(), null, null, null, reason, null,
                        clock.getAsLong()));
                count++;
            }
        }
        return count;
    }

    public synchronized int conversationCount() {
        return conversations.size();
    }

    public synchronized int messageCount() {
        return messages.size();
    }

    private static Message copy(Message m, String status, String content, Long jobId, String analysis, String model,
                                String sources, String error, Long latency, Long completedAt) {
        return new Message(m.id(), m.conversationId(), m.role(), content, status, jobId, analysis, model, sources,
                m.attachmentType(), m.attachmentId(), m.attachmentName(), error, latency, m.createdAt(), completedAt);
    }
}
