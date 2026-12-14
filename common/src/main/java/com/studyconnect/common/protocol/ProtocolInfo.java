package com.studyconnect.common.protocol;


public final class ProtocolInfo {
    public static final int VERSION_LEGACY = 1;
    public static final int VERSION_GROUPS = 2;
    public static final int CURRENT = VERSION_GROUPS;

    public static final String FEATURE_GROUP_CHAT = "GROUP_CHAT";
    public static final String FEATURE_GROUP_CALL = "GROUP_CALL";
    public static final String FEATURE_STUDY_GROUPS = "STUDY_GROUPS";
    public static final String FEATURE_DOCUMENT_LIBRARY = "DOCUMENT_LIBRARY";

    private ProtocolInfo() {
    }
}
