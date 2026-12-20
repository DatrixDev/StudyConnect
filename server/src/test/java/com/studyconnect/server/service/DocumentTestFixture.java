package com.studyconnect.server.service;

import com.studyconnect.common.dto.DocumentCommandDTO;
import com.studyconnect.common.dto.DocumentDTO;
import com.studyconnect.common.dto.GroupCommandDTO;
import com.studyconnect.common.dto.GroupMemberDTO;
import com.studyconnect.common.dto.StudyGroupCommandDTO;
import com.studyconnect.common.dto.StudyGroupDTO;
import com.studyconnect.server.model.dao.InMemoryDocumentDAO;
import com.studyconnect.server.model.dao.InMemoryGroupChatDAO;
import com.studyconnect.server.model.dao.InMemoryStudyGroupDAO;
import com.studyconnect.server.model.dao.InMemoryUserDAO;

import java.util.List;
import java.util.UUID;


public final class DocumentTestFixture {
    public final long an;
    public final long binh;
    public final long chi;
    public final long dung;
    public final InMemoryUserDAO users = new InMemoryUserDAO();
    public final InMemoryGroupChatDAO chats;
    public final GroupChatService groups;
    public final InMemoryStudyGroupDAO studyDAO;
    public final StudyGroupService study;
    public final InMemoryDocumentDAO documentDAO;
    public final DocumentService documents;
    public final StudyGroupDTO privateGroup;
    public final StudyGroupDTO publicGroup;

    public DocumentTestFixture(long firstUserId, long maxBytes) throws Exception {
        an = firstUserId;
        binh = firstUserId + 1;
        chi = firstUserId + 2;
        dung = firstUserId + 3;
        users.add(an, "an" + an, "An");
        users.add(binh, "binh" + binh, "Bình");
        users.add(chi, "chi" + chi, "Chi");
        users.add(dung, "dung" + dung, "Dũng");
        chats = new InMemoryGroupChatDAO(users);
        groups = new GroupChatService(chats, users, 20);
        studyDAO = new InMemoryStudyGroupDAO(chats, users);
        study = new StudyGroupService(studyDAO, groups, users);
        documentDAO = new InMemoryDocumentDAO(studyDAO, users);
        documents = new DocumentService(documentDAO, studyDAO, maxBytes);

        StudyGroupDTO hidden = createGroup("Ôn thi CTDL (riêng)", StudyGroupDTO.PRIVATE, StudyGroupDTO.JOIN_INVITE_ONLY);
        groups.addMembers(an, GroupCommandDTO.forUsers(hidden.getChatGroupId(), List.of(binh, chi)));
        groups.setRole(an, GroupCommandDTO.setRole(hidden.getChatGroupId(), chi, GroupMemberDTO.ADMIN));
        privateGroup = study.get(an, hidden.getId());
        publicGroup = createGroup("Giải tích 1", StudyGroupDTO.PUBLIC, StudyGroupDTO.JOIN_OPEN);
    }

    private StudyGroupDTO createGroup(String name, String visibility, String policy) throws Exception {
        StudyGroupCommandDTO command = new StudyGroupCommandDTO();
        command.setRequestId(UUID.randomUUID().toString());
        command.setName(name);
        command.setSubject("Toán");
        command.setGroupType(StudyGroupDTO.TYPE_SUBJECT);
        command.setVisibility(visibility);
        command.setJoinPolicy(policy);
        return study.create(an, command).value();
    }

    public static DocumentCommandDTO meta(String title, String subject, String visibility, long studyGroupId) {
        DocumentCommandDTO meta = new DocumentCommandDTO();
        meta.setRequestId(UUID.randomUUID().toString());
        meta.setTitle(title);
        meta.setSubject(subject);
        meta.setDescription("Mô tả " + title);
        meta.setVisibility(visibility);
        meta.setStudyGroupId(studyGroupId);
        return meta;
    }


    public DocumentService.Saved upload(long userId, DocumentCommandDTO meta, String fileName, long size)
            throws Exception {
        DocumentService.UploadPlan plan = documents.prepareUpload(userId, meta, fileName, size);
        return documents.saveUpload(plan, UUID.randomUUID() + "." + plan.format().extension(), sha(meta.getRequestId()));
    }

    /** SHA-256 giả lập khác nhau cho mỗi lần tải lên (test chống trùng dùng hàm này với cùng nội dung). */
    public static String sha(String content) throws Exception {
        byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                .digest(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return java.util.HexFormat.of().formatHex(digest);
    }

    public DocumentDTO uploadPublic(long userId, String title, String fileName) throws Exception {
        return upload(userId, meta(title, "Cấu trúc dữ liệu", DocumentDTO.PUBLIC, 0), fileName, 1000).document();
    }

    public DocumentDTO uploadToGroup(long userId, StudyGroupDTO group, String title, String fileName) throws Exception {
        return upload(userId, meta(title, "Cấu trúc dữ liệu", DocumentDTO.STUDY_GROUP, group.getId()), fileName, 1000)
                .document();
    }
}
