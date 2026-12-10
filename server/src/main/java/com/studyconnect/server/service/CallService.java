package com.studyconnect.server.service;

import com.studyconnect.common.dto.CallDTO;
import com.studyconnect.common.dto.CallRequestDTO;
import com.studyconnect.server.network.tcp.ClientConnectionManager;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class CallService {
    private static final String RINGING = "RINGING";
    private static final String ACCEPTED = "ACCEPTED";
    private static final String REJECTED = "REJECTED";
    private static final String ENDED = "ENDED";

    private final ClientConnectionManager connectionManager;



    private final Map<Long,String> activeCallsByUser = new ConcurrentHashMap<>();
    private final Map<String , CallDTO> calls = new ConcurrentHashMap<>();

    public CallService(ClientConnectionManager connectionManager) {
        if(connectionManager == null ) {
            throw new IllegalArgumentException(
                    "ConnectionManager không được null"
            );
        }
        this.connectionManager = connectionManager;
    }

    public synchronized CallDTO requestCall (long callerId, CallRequestDTO request){
        if(request == null) {
            throw new IllegalArgumentException(
                    "Thông tin cuộc gọi không hợp lệ"
            );
        }
        long calleeId = request.getCalleeId();
        if(callerId <= 0 || calleeId <=0 || callerId == calleeId) {
            throw new IllegalArgumentException(
                    "Người gọi hoặc người nhận không hợp lệ"
            );
        }

        String type = request.getType();

        if(type == null || (!type.equalsIgnoreCase("AUDIO") && !type.equalsIgnoreCase("VIDEO"))){
            throw new IllegalArgumentException(
                    "Loại cuộc gọi phải là AUDIO hoặc VIDEO"
            );
        }

        if(!connectionManager.getOnlineUserIds().contains(calleeId)) {
            throw new NoSuchElementException(
                    "Người nhận không online"
            );
        }

        if(activeCallsByUser.containsKey(callerId) || activeCallsByUser.containsKey(calleeId)) {
            throw new IllegalArgumentException(
                    "Người dùng đang có cuộc gọi khác"
            );
        }
        long now = System.currentTimeMillis();

        CallDTO call = new CallDTO(
                UUID.randomUUID().toString(),
                callerId,
                calleeId,
                type.toUpperCase(),
                RINGING,
                now
        );
        calls.put(call.getCallId(), call);
        activeCallsByUser.put(callerId, call.getCallId());
        activeCallsByUser.put(calleeId,call.getCallId());

        return call;
    }
    public synchronized CallDTO acceptCall (
            long userId,
            String callId
    ) {
        CallDTO call = requireCall(callId);
        if(call.getCalleeId() != userId) {
            throw new SecurityException(
                    "Bạn không phải người nhận cuộc gọi này"
            );
        }
        if(!RINGING.equals(call.getStatus())) {
            throw new IllegalArgumentException(
                    "Cuộc gọi không còn ở trạng thái chờ"
            );
        }
        call.setStatus(ACCEPTED);
        return call;

    }

    public synchronized CallDTO rejectCall(
            long userId,
            String callId
    ) {
        CallDTO call = requireCall(callId);
        if(call.getCalleeId() != userId){
            throw new SecurityException(
                    "Cuộc gọi không hợp lệ"
            );
        }
        if(!RINGING.equals(call.getStatus())) {
            throw new IllegalArgumentException(
                    "Cuộc gọi không còn ở trạng thái chờ"
            );
        }
        call.setStatus(REJECTED);
        clearActiveUsers(call);
        return call;
    }
    public synchronized CallDTO endCall (long userId,String callId){
        CallDTO call = requireCall(callId);
        if (call.getCallerId() != userId
                && call.getCalleeId() != userId) {
            throw new SecurityException(
                    "Bạn không thuộc cuộc gọi này"
            );
        }

        if (!RINGING.equals(call.getStatus())
                && !ACCEPTED.equals(call.getStatus())) {
            throw new IllegalArgumentException(
                    "Cuộc gọi đã kết thúc"
            );
        }

        call.setStatus(ENDED);
        clearActiveUsers(call);
        return call;
    }
    private  synchronized CallDTO requireCall(
            String callId
    ){
        if(callId == null || callId.isBlank()) {
            throw new IllegalArgumentException(
                    "Mã cuộc gọi không hợp lệ"
            );
        }
        CallDTO call = calls.get(callId);
        if(call == null) {
            throw new NoSuchElementException(
                    "Không tìm thất cuộc gọi"
            );
        }
        return call;
    }

    private void clearActiveUsers(CallDTO call) {
        activeCallsByUser.remove(
                call.getCallerId(),
                call.getCallId()
        );

        activeCallsByUser.remove(
                call.getCalleeId(),
                call.getCallId()
        );
    }

    public synchronized CallDTO disconnectUser(long userId) {
        String callId = activeCallsByUser.get(userId);
        return callId == null ? null : endCall(userId, callId);
    }

}
