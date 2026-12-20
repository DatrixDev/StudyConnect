package com.studyconnect.common.protocol;


public final class ProtocolInfo {
    public static final int VERSION_LEGACY = 1;
    public static final int VERSION_GROUPS = 2;






    public static final int VERSION_RBAC = 3;




    public static final int VERSION_MEDIA_CRYPTO = 4;
    public static final int CURRENT = VERSION_MEDIA_CRYPTO;

    public static final String FEATURE_GROUP_CHAT = "GROUP_CHAT";
    public static final String FEATURE_GROUP_CALL = "GROUP_CALL";
    public static final String FEATURE_STUDY_GROUPS = "STUDY_GROUPS";
    public static final String FEATURE_DOCUMENT_LIBRARY = "DOCUMENT_LIBRARY";
    public static final String FEATURE_RBAC = "RBAC";
    public static final String FEATURE_MODERATION = "MODERATION";
    public static final String FEATURE_DOCUMENT_STATS = "DOCUMENT_STATS";

    public static final String FEATURE_AI_CONVERSATIONS = "AI_CONVERSATIONS";




    public static final String FEATURE_AI_LEARNING = "AI_LEARNING";




    public static final String FEATURE_AI_MODERATION = "AI_MODERATION";

    private ProtocolInfo() {
    }
}
