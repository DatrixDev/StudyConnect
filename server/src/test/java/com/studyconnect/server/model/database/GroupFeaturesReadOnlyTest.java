package com.studyconnect.server.model.database;

import com.studyconnect.common.dto.DocumentCommandDTO;
import com.studyconnect.server.model.dao.DocumentDAO;
import com.studyconnect.server.model.dao.GroupCallHistoryDAO;
import com.studyconnect.server.model.dao.GroupChatDAO;
import com.studyconnect.server.model.dao.StudyGroupDAO;
import com.studyconnect.server.model.dao.UserDAO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;


@EnabledIfSystemProperty(named = "studyconnect.test.mysql.groups", matches = "true")
class GroupFeaturesReadOnlyTest {
    @Test
    void adminQueriesWorkOnInstalledSchema() throws Exception {
        GroupChatDAO chats = new GroupChatDAO();
        StudyGroupDAO studyGroups = new StudyGroupDAO(chats);
        DocumentDAO documents = new DocumentDAO();
        assertNotNull(chats.findGroupsForAdmin(20));
        assertNotNull(chats.findMembershipsForAdmin(20));
        assertTrue(chats.countGroups() >= 0);
        assertTrue(chats.countMessages() >= 0);
        assertNotNull(new GroupCallHistoryDAO().findRecentForAdmin(20));
        assertNotNull(studyGroups.findForAdmin(20));
        assertNotNull(studyGroups.findPostsForAdmin(20));
        assertTrue(studyGroups.countStudyGroups() >= 0);
        assertNotNull(documents.findForAdmin(20));
        assertNotNull(documents.findReportsForAdmin(20));
        assertTrue(documents.countDocuments() >= 0);
        assertTrue(documents.countOpenReports() >= 0);
    }

    @Test
    void userFacingQueriesWorkForExistingUsers() throws Exception {
        GroupChatDAO chats = new GroupChatDAO();
        StudyGroupDAO studyGroups = new StudyGroupDAO(chats);
        DocumentDAO documents = new DocumentDAO();
        for (var user : new UserDAO().findAllForAdmin()) {
            assertNotNull(chats.findConversations(user.id()));
            assertNotNull(studyGroups.search(user.id(), null, false, null, 0, 20));
            assertNotNull(studyGroups.search(user.id(), "a", true, null, 0, 20));
            assertNotNull(studyGroups.findPendingForUser(user.id(), 20));
            for (String scope : new String[]{DocumentCommandDTO.SCOPE_ALL, DocumentCommandDTO.SCOPE_PUBLIC,
                    DocumentCommandDTO.SCOPE_GROUPS, DocumentCommandDTO.SCOPE_MINE}) {
                assertNotNull(documents.search(user.id(), scope, 0, null, null, null, 0, 20));
            }
            assertNotNull(documents.search(user.id(), DocumentCommandDTO.SCOPE_ALL, 0, "50%_", "toán", "PDF", 0, 20));
        }
    }
}
