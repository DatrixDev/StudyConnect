package com.studyconnect.server.service;

import com.studyconnect.common.dto.CallDTO;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Thread-safe, ephemeral one-to-one call signaling.
 * No media transport is established by this service.
 */
public class CallService {
    private final Map<String, CallDTO> calls = new HashMap<>();
    private final Map<Long, String> userCalls = new HashMap<>();

    public synchronized CallDTO invite(long callerId, long calleeId, String type) {
        if (callerId <= 0 || calleeId <= 0 || callerId == calleeId)
            throw new IllegalArgumentException("Người nhận cuộc gọi không hợp lệ");
        if (!"AUDIO".equals(type) && !"VIDEO".equals(type))
            throw new IllegalArgumentException("Loại cuộc gọi phải là AUDIO hoặc VIDEO");
        if (userCalls.containsKey(callerId) || userCalls.containsKey(calleeId))
            throw new IllegalStateException("Một trong hai người đang có cuộc gọi khác");
        CallDTO call = new CallDTO(UUID.randomUUID().toString(), callerId, calleeId, type,
                "RINGING", System.currentTimeMillis());
        calls.put(call.getCallId(), call);
        userCalls.put(callerId, call.getCallId());
        userCalls.put(calleeId, call.getCallId());
        return call;
    }

    public synchronized CallDTO accept(long userId, String id) {
        CallDTO call = require(id);
        if (call.getCalleeId() != userId || !"RINGING".equals(call.getStatus()))
            throw new IllegalArgumentException("Không thể nhận cuộc gọi này");
        call.setStatus("ACTIVE");
        return call;
    }

    public synchronized CallDTO reject(long userId, String id) {
        CallDTO call = require(id);
        if (call.getCalleeId() != userId || !"RINGING".equals(call.getStatus()))
            throw new IllegalArgumentException("Không thể từ chối cuộc gọi này");
        call.setStatus("REJECTED");
        release(call);
        return call;
    }

    public synchronized CallDTO end(long userId, String id) {
        CallDTO call = require(id);
        if (call.getCallerId() != userId && call.getCalleeId() != userId)
            throw new SecurityException("Bạn không thuộc cuộc gọi");
        call.setStatus("ENDED");
        release(call);
        return call;
    }

    public synchronized CallDTO cancelIfPresent(long userId, String id) {
        CallDTO call = calls.get(id);
        if (call == null) return null;
        return end(userId, id);
    }

    private CallDTO require(String id) {
        CallDTO call = id == null ? null : calls.get(id);
        if (call == null) throw new IllegalArgumentException("Cuộc gọi không tồn tại");
        return call;
    }

    private void release(CallDTO call) {
        calls.remove(call.getCallId());
        userCalls.remove(call.getCallerId(), call.getCallId());
        userCalls.remove(call.getCalleeId(), call.getCallId());
    }
}
