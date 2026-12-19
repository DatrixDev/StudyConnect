package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;


public class CreateGroupDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private String requestId;
    private String name;
    private List<Long> memberIds = new ArrayList<>();

    public CreateGroupDTO() {
    }

    public CreateGroupDTO(String requestId, String name, List<Long> memberIds) {
        this.requestId = requestId;
        this.name = name;
        setMemberIds(memberIds);
    }

    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public List<Long> getMemberIds() { return memberIds == null ? List.of() : memberIds; }
    public void setMemberIds(List<Long> memberIds) {
        this.memberIds = memberIds == null ? new ArrayList<>() : new ArrayList<>(memberIds);
    }
}
