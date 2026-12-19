package com.studyconnect.common.dto;

import java.io.Serializable;


public class StudyGroupDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String TYPE_SUBJECT = "SUBJECT";
    public static final String TYPE_CLASS = "CLASS";
    public static final String TYPE_TOPIC = "TOPIC";

    public static final String PUBLIC = "PUBLIC";
    public static final String PRIVATE = "PRIVATE";

    public static final String JOIN_OPEN = "OPEN";
    public static final String JOIN_APPROVAL = "APPROVAL";
    public static final String JOIN_INVITE_ONLY = "INVITE_ONLY";

    private long id;
    private long chatGroupId;
    private String name;
    private String description;
    private String subject;
    private String groupType;
    private String visibility;
    private String joinPolicy;
    private long ownerId;
    private String ownerName;
    private long createdBy;
    private long createdAt;
    private long updatedAt;
    private int memberCount;
    private int maxMembers;
    private String status;
    
    private String myRole;
    
    private String myPendingKind;
    private long myPendingRequestId;
    
    private int pendingRequestCount;

    public boolean isMember() {
        return myRole != null;
    }

    public boolean isManager() {
        return GroupMemberDTO.OWNER.equals(myRole) || GroupMemberDTO.ADMIN.equals(myRole);
    }

    public boolean isOwner() {
        return GroupMemberDTO.OWNER.equals(myRole);
    }

    public boolean isPrivate() {
        return PRIVATE.equals(visibility);
    }

    public static String typeLabel(String type) {
        if (TYPE_CLASS.equals(type)) return "Lớp học";
        if (TYPE_TOPIC.equals(type)) return "Chủ đề";
        return "Môn học";
    }

    public static String joinPolicyLabel(String policy) {
        if (JOIN_OPEN.equals(policy)) return "Tham gia tự do";
        if (JOIN_INVITE_ONLY.equals(policy)) return "Chỉ qua lời mời";
        return "Cần duyệt yêu cầu";
    }

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }
    public long getChatGroupId() { return chatGroupId; }
    public void setChatGroupId(long chatGroupId) { this.chatGroupId = chatGroupId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }
    public String getGroupType() { return groupType; }
    public void setGroupType(String groupType) { this.groupType = groupType; }
    public String getVisibility() { return visibility; }
    public void setVisibility(String visibility) { this.visibility = visibility; }
    public String getJoinPolicy() { return joinPolicy; }
    public void setJoinPolicy(String joinPolicy) { this.joinPolicy = joinPolicy; }
    public long getOwnerId() { return ownerId; }
    public void setOwnerId(long ownerId) { this.ownerId = ownerId; }
    public String getOwnerName() { return ownerName; }
    public void setOwnerName(String ownerName) { this.ownerName = ownerName; }
    public long getCreatedBy() { return createdBy; }
    public void setCreatedBy(long createdBy) { this.createdBy = createdBy; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    public long getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(long updatedAt) { this.updatedAt = updatedAt; }
    public int getMemberCount() { return memberCount; }
    public void setMemberCount(int memberCount) { this.memberCount = memberCount; }
    public int getMaxMembers() { return maxMembers; }
    public void setMaxMembers(int maxMembers) { this.maxMembers = maxMembers; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getMyRole() { return myRole; }
    public void setMyRole(String myRole) { this.myRole = myRole; }
    public String getMyPendingKind() { return myPendingKind; }
    public void setMyPendingKind(String myPendingKind) { this.myPendingKind = myPendingKind; }
    public long getMyPendingRequestId() { return myPendingRequestId; }
    public void setMyPendingRequestId(long myPendingRequestId) { this.myPendingRequestId = myPendingRequestId; }
    public int getPendingRequestCount() { return pendingRequestCount; }
    public void setPendingRequestCount(int pendingRequestCount) { this.pendingRequestCount = pendingRequestCount; }
}
