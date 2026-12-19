package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;


public class StudyGroupCommandDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String SCOPE_ALL = "ALL";
    public static final String SCOPE_MINE = "MINE";

    private long studyGroupId;
    
    private String requestId;
    
    private long chatGroupId;
    private String name;
    private String description;
    private String subject;
    private String groupType;
    private String visibility;
    private String joinPolicy;

    private String query;
    private String scope;
    private String groupTypeFilter;
    private int offset;
    private int limit;

    private List<Long> userIds = new ArrayList<>();
    private long joinRequestId;
    private boolean approve;
    private String message;

    private long postId;
    private long parentPostId;
    private Long beforePostId;
    private String content;

    public StudyGroupCommandDTO() {
    }

    public static StudyGroupCommandDTO forGroup(long studyGroupId) {
        StudyGroupCommandDTO command = new StudyGroupCommandDTO();
        command.setStudyGroupId(studyGroupId);
        return command;
    }

    public static StudyGroupCommandDTO search(String query, String scope, String groupType, int offset, int limit) {
        StudyGroupCommandDTO command = new StudyGroupCommandDTO();
        command.setQuery(query);
        command.setScope(scope);
        command.setGroupTypeFilter(groupType);
        command.setOffset(offset);
        command.setLimit(limit);
        return command;
    }

    public static StudyGroupCommandDTO decide(long joinRequestId, boolean approve) {
        StudyGroupCommandDTO command = new StudyGroupCommandDTO();
        command.setJoinRequestId(joinRequestId);
        command.setApprove(approve);
        return command;
    }

    public static StudyGroupCommandDTO invite(long studyGroupId, List<Long> userIds) {
        StudyGroupCommandDTO command = forGroup(studyGroupId);
        command.setUserIds(userIds);
        return command;
    }

    public static StudyGroupCommandDTO post(long studyGroupId, long parentPostId, String requestId, String content) {
        StudyGroupCommandDTO command = forGroup(studyGroupId);
        command.setParentPostId(parentPostId);
        command.setRequestId(requestId);
        command.setContent(content);
        return command;
    }

    public long getStudyGroupId() { return studyGroupId; }
    public void setStudyGroupId(long studyGroupId) { this.studyGroupId = studyGroupId; }
    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }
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
    public String getQuery() { return query; }
    public void setQuery(String query) { this.query = query; }
    public String getScope() { return scope; }
    public void setScope(String scope) { this.scope = scope; }
    public String getGroupTypeFilter() { return groupTypeFilter; }
    public void setGroupTypeFilter(String groupTypeFilter) { this.groupTypeFilter = groupTypeFilter; }
    public int getOffset() { return offset; }
    public void setOffset(int offset) { this.offset = offset; }
    public int getLimit() { return limit; }
    public void setLimit(int limit) { this.limit = limit; }
    public List<Long> getUserIds() { return userIds == null ? List.of() : userIds; }
    public void setUserIds(List<Long> userIds) {
        this.userIds = userIds == null ? new ArrayList<>() : new ArrayList<>(userIds);
    }
    public long getJoinRequestId() { return joinRequestId; }
    public void setJoinRequestId(long joinRequestId) { this.joinRequestId = joinRequestId; }
    public boolean isApprove() { return approve; }
    public void setApprove(boolean approve) { this.approve = approve; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public long getPostId() { return postId; }
    public void setPostId(long postId) { this.postId = postId; }
    public long getParentPostId() { return parentPostId; }
    public void setParentPostId(long parentPostId) { this.parentPostId = parentPostId; }
    public Long getBeforePostId() { return beforePostId; }
    public void setBeforePostId(Long beforePostId) { this.beforePostId = beforePostId; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
}
