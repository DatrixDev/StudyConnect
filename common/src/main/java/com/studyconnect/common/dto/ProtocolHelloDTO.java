package com.studyconnect.common.dto;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;


public class ProtocolHelloDTO implements Serializable {
    private static final long serialVersionUID = 1L;

    private int protocolVersion;
    private String application;
    private List<String> features = new ArrayList<>();
    private int maxGroupMembers;
    private int maxGroupCallParticipants;
    private int maxGroupNameLength;
    private int maxMessageLength;
    private long maxDocumentBytes;
    private List<String> documentExtensions = new ArrayList<>();
    private List<String> previewExtensions = new ArrayList<>();

    public ProtocolHelloDTO() {
    }

    public ProtocolHelloDTO(int protocolVersion, String application) {
        this.protocolVersion = protocolVersion;
        this.application = application;
    }

    public int getProtocolVersion() { return protocolVersion; }
    public void setProtocolVersion(int protocolVersion) { this.protocolVersion = protocolVersion; }
    public String getApplication() { return application; }
    public void setApplication(String application) { this.application = application; }
    public List<String> getFeatures() { return features == null ? List.of() : features; }
    public void setFeatures(List<String> features) {
        this.features = features == null ? new ArrayList<>() : new ArrayList<>(features);
    }
    public boolean hasFeature(String feature) { return getFeatures().contains(feature); }
    public int getMaxGroupMembers() { return maxGroupMembers; }
    public void setMaxGroupMembers(int maxGroupMembers) { this.maxGroupMembers = maxGroupMembers; }
    public int getMaxGroupCallParticipants() { return maxGroupCallParticipants; }
    public void setMaxGroupCallParticipants(int value) { this.maxGroupCallParticipants = value; }
    public int getMaxGroupNameLength() { return maxGroupNameLength; }
    public void setMaxGroupNameLength(int maxGroupNameLength) { this.maxGroupNameLength = maxGroupNameLength; }
    public int getMaxMessageLength() { return maxMessageLength; }
    public void setMaxMessageLength(int maxMessageLength) { this.maxMessageLength = maxMessageLength; }
    public long getMaxDocumentBytes() { return maxDocumentBytes; }
    public void setMaxDocumentBytes(long maxDocumentBytes) { this.maxDocumentBytes = maxDocumentBytes; }
    public List<String> getDocumentExtensions() { return documentExtensions == null ? List.of() : documentExtensions; }
    public void setDocumentExtensions(List<String> values) {
        this.documentExtensions = values == null ? new ArrayList<>() : new ArrayList<>(values);
    }
    public List<String> getPreviewExtensions() { return previewExtensions == null ? List.of() : previewExtensions; }
    public void setPreviewExtensions(List<String> values) {
        this.previewExtensions = values == null ? new ArrayList<>() : new ArrayList<>(values);
    }
}
