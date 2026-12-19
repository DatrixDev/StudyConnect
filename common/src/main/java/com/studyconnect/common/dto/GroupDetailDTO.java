package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;


public class GroupDetailDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private ConversationDTO conversation;
    private List<GroupMemberDTO> members = new ArrayList<>();
    private int maxMembers;
    private String historyPolicy;

    public GroupDetailDTO() {
    }

    public GroupDetailDTO(ConversationDTO conversation, List<GroupMemberDTO> members,
                          int maxMembers, String historyPolicy) {
        this.conversation = conversation;
        setMembers(members);
        this.maxMembers = maxMembers;
        this.historyPolicy = historyPolicy;
    }

    public ConversationDTO getConversation() { return conversation; }
    public void setConversation(ConversationDTO conversation) { this.conversation = conversation; }
    public List<GroupMemberDTO> getMembers() { return members == null ? List.of() : members; }
    public void setMembers(List<GroupMemberDTO> members) {
        this.members = members == null ? new ArrayList<>() : new ArrayList<>(members);
    }
    public int getMaxMembers() { return maxMembers; }
    public void setMaxMembers(int maxMembers) { this.maxMembers = maxMembers; }
    public String getHistoryPolicy() { return historyPolicy; }
    public void setHistoryPolicy(String historyPolicy) { this.historyPolicy = historyPolicy; }
}
