package com.studyconnect.common.dto;

import com.studyconnect.common.util.DocumentFormats;

import java.io.Serializable;


public class DocumentDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String PUBLIC = "PUBLIC";
    public static final String STUDY_GROUP = "STUDY_GROUP";
    public static final String ACTIVE = "ACTIVE";
    public static final String HIDDEN = "HIDDEN";
    public static final String DELETED = "DELETED";

    private long id;
    private String title;
    private String description;
    private String subject;
    private String fileKind;
    private String originalName;
    private String extension;
    private String mimeType;
    private long sizeBytes;
    private long uploaderId;
    private String uploaderName;
    private String uploaderAvatarUrl;
    private String visibility;
    private long studyGroupId;
    private String studyGroupName;
    private long chatGroupId;
    private String status;
    private int downloadCount;
    private int viewCount;
    private long createdAt;
    private long updatedAt;
    private String previewMode;
    private boolean canEdit;
    private boolean canDelete;
    private boolean reportedByMe;

    public long getId() { return id; }
    public void setId(long id) { this.id = id; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }
    public String getFileKind() { return fileKind; }
    public void setFileKind(String fileKind) { this.fileKind = fileKind; }
    public String getOriginalName() { return originalName; }
    public void setOriginalName(String originalName) { this.originalName = originalName; }
    public String getExtension() { return extension; }
    public void setExtension(String extension) { this.extension = extension; }
    public String getMimeType() { return mimeType; }
    public void setMimeType(String mimeType) { this.mimeType = mimeType; }
    public long getSizeBytes() { return sizeBytes; }
    public void setSizeBytes(long sizeBytes) { this.sizeBytes = sizeBytes; }
    public long getUploaderId() { return uploaderId; }
    public void setUploaderId(long uploaderId) { this.uploaderId = uploaderId; }
    public String getUploaderName() { return uploaderName; }
    public void setUploaderName(String uploaderName) { this.uploaderName = uploaderName; }
    public String getUploaderAvatarUrl() { return uploaderAvatarUrl; }
    public void setUploaderAvatarUrl(String uploaderAvatarUrl) { this.uploaderAvatarUrl = uploaderAvatarUrl; }
    public String getVisibility() { return visibility; }
    public void setVisibility(String visibility) { this.visibility = visibility; }
    public long getStudyGroupId() { return studyGroupId; }
    public void setStudyGroupId(long studyGroupId) { this.studyGroupId = studyGroupId; }
    public String getStudyGroupName() { return studyGroupName; }
    public void setStudyGroupName(String studyGroupName) { this.studyGroupName = studyGroupName; }
    public long getChatGroupId() { return chatGroupId; }
    public void setChatGroupId(long chatGroupId) { this.chatGroupId = chatGroupId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public int getDownloadCount() { return downloadCount; }
    public void setDownloadCount(int downloadCount) { this.downloadCount = downloadCount; }
    public int getViewCount() { return viewCount; }
    public void setViewCount(int viewCount) { this.viewCount = viewCount; }
    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    public long getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(long updatedAt) { this.updatedAt = updatedAt; }
    public String getPreviewMode() {
        if (previewMode != null) return previewMode;
        return DocumentFormats.forExtension(extension).map(DocumentFormats.Format::preview)
                .orElse(DocumentFormats.PREVIEW_NONE);
    }
    public void setPreviewMode(String previewMode) { this.previewMode = previewMode; }
    public boolean isCanEdit() { return canEdit; }
    public void setCanEdit(boolean canEdit) { this.canEdit = canEdit; }
    public boolean isCanDelete() { return canDelete; }
    public void setCanDelete(boolean canDelete) { this.canDelete = canDelete; }
    public boolean isReportedByMe() { return reportedByMe; }
    public void setReportedByMe(boolean reportedByMe) { this.reportedByMe = reportedByMe; }

    public boolean isGroupDocument() {
        return STUDY_GROUP.equals(visibility);
    }

    public boolean isPreviewable() {
        return !DocumentFormats.PREVIEW_NONE.equals(getPreviewMode());
    }

    public boolean isHidden() {
        return HIDDEN.equals(status);
    }
}
