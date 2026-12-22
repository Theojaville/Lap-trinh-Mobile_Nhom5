package com.prosumerchat.app.data.remote.firebase;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.prosumerchat.app.data.local.room.ChatMemberEntity;

import org.junit.Test;

/**
 * Unit test cho GroupRbacPolicy (FR-04.01 & FR-04.02):
 * - Tạo nhóm (>= 2 bạn bè + tên hợp lệ)
 * - Phân quyền 3 cấp OWNER / MODERATOR / MEMBER
 * - Announcement Mode, rời nhóm, ghim tối đa 5 tin
 */
public class GroupRbacPolicyTest {

    @Test
    public void canCreateGroup_requiresValidTitleAndAtLeastTwoOtherMembers() {
        assertFalse(GroupRbacPolicy.canCreateGroup("   ", 3));
        assertFalse(GroupRbacPolicy.canCreateGroup("Nhóm 5", 1));
        assertTrue(GroupRbacPolicy.canCreateGroup("Nhóm 5", 2));
    }

    @Test
    public void rbacMatrix_enforcesOwnerModeratorAndMemberPermissions() {
        String owner = ChatMemberEntity.ROLE_OWNER;
        String mod = ChatMemberEntity.ROLE_MODERATOR;
        String member = ChatMemberEntity.ROLE_MEMBER;

        // Announcement mode: chỉ OWNER/MOD gửi được khi bật
        assertTrue(GroupRbacPolicy.canSendMessage(false, member));
        assertFalse(GroupRbacPolicy.canSendMessage(true, member));
        assertTrue(GroupRbacPolicy.canSendMessage(true, mod));
        assertTrue(GroupRbacPolicy.canSendMessage(true, owner));

        // Bổ nhiệm / bãi nhiệm MOD & bật Announcement Mode: chỉ OWNER
        assertTrue(GroupRbacPolicy.canAssignModerator(owner, member, false));
        assertFalse(GroupRbacPolicy.canAssignModerator(mod, member, false));
        assertTrue(GroupRbacPolicy.canToggleAnnouncementMode(owner));
        assertFalse(GroupRbacPolicy.canToggleAnnouncementMode(mod));

        // Xóa thành viên: OWNER xóa MOD/MEMBER; MOD chỉ xóa MEMBER
        assertTrue(GroupRbacPolicy.canRemoveMember(owner, mod, false));
        assertTrue(GroupRbacPolicy.canRemoveMember(mod, member, false));
        assertFalse(GroupRbacPolicy.canRemoveMember(mod, mod, false));
        assertFalse(GroupRbacPolicy.canRemoveMember(mod, owner, false));
        assertFalse(GroupRbacPolicy.canRemoveMember(owner, owner, true));

        // Rời nhóm: OWNER chỉ rời trực tiếp khi còn 1 mình (giải tán)
        assertFalse(GroupRbacPolicy.canLeaveGroupDirectly(owner, 3));
        assertTrue(GroupRbacPolicy.canLeaveGroupDirectly(owner, 1));
        assertTrue(GroupRbacPolicy.canLeaveGroupDirectly(member, 3));

        // Ghim tin nhắn: OWNER/MOD, tối đa 5 tin
        assertTrue(GroupRbacPolicy.canPinMessages(owner));
        assertTrue(GroupRbacPolicy.canPinMessages(mod));
        assertFalse(GroupRbacPolicy.canPinMessages(member));
        assertTrue(GroupRbacPolicy.canPinMore(4));
        assertFalse(GroupRbacPolicy.canPinMore(5));

        // Giải tán nhóm: chỉ OWNER; Xóa tin vi phạm: OWNER và MODERATOR
        assertTrue(GroupRbacPolicy.canDisbandGroup(owner));
        assertFalse(GroupRbacPolicy.canDisbandGroup(mod));
        assertFalse(GroupRbacPolicy.canDisbandGroup(member));

        assertTrue(GroupRbacPolicy.canDeleteViolatingMessage(owner));
        assertTrue(GroupRbacPolicy.canDeleteViolatingMessage(mod));
        assertFalse(GroupRbacPolicy.canDeleteViolatingMessage(member));

        // FR-04.02: Nhóm chat luôn văn bản thường (không áp dụng E2EE Phase 2)
        assertFalse(GroupRbacPolicy.isEncryptionAllowed("GROUP"));
        assertTrue(GroupRbacPolicy.isEncryptionAllowed("DIRECT"));

        // Thẻ 2: Chỉ OWNER bật/tắt nhóm bảo mật & chặn sao chép/chuyển tiếp
        assertTrue(GroupRbacPolicy.canToggleSecureGroup(owner));
        assertFalse(GroupRbacPolicy.canToggleSecureGroup(mod));
        assertFalse(GroupRbacPolicy.canToggleSecureGroup(member));

        assertTrue(GroupRbacPolicy.canToggleNoForward(owner));
        assertFalse(GroupRbacPolicy.canToggleNoForward(mod));
        assertFalse(GroupRbacPolicy.canToggleNoForward(member));

        // Thẻ 2: Khi isNoForward == true, chỉ OWNER và MODERATOR được sao chép/chuyển tiếp; MEMBER bị chặn
        assertTrue(GroupRbacPolicy.canCopyOrForward(false, member));
        assertFalse(GroupRbacPolicy.canCopyOrForward(true, member));
        assertTrue(GroupRbacPolicy.canCopyOrForward(true, mod));
        assertTrue(GroupRbacPolicy.canCopyOrForward(true, owner));
    }

    @Test
    public void canViewAuditLog_onlyOwnerAndModerator() {
        assertTrue(GroupRbacPolicy.canViewAuditLog(ChatMemberEntity.ROLE_OWNER));
        assertTrue(GroupRbacPolicy.canViewAuditLog(ChatMemberEntity.ROLE_MODERATOR));
        assertFalse(GroupRbacPolicy.canViewAuditLog(ChatMemberEntity.ROLE_MEMBER));
        assertFalse(GroupRbacPolicy.canViewAuditLog(null));
    }

    @Test
    public void canPinDocument_onlyOwnerAndModerator() {
        assertTrue(GroupRbacPolicy.canPinDocument(ChatMemberEntity.ROLE_OWNER));
        assertTrue(GroupRbacPolicy.canPinDocument(ChatMemberEntity.ROLE_MODERATOR));
        assertFalse(GroupRbacPolicy.canPinDocument(ChatMemberEntity.ROLE_MEMBER));
        assertFalse(GroupRbacPolicy.canPinDocument(null));
    }

    @Test
    public void canAssignTask_respectsAnnouncementModeAndAdminOnlySwitch() {
        assertTrue(GroupRbacPolicy.canAssignTask(ChatMemberEntity.ROLE_MEMBER, false, false));
        assertFalse(GroupRbacPolicy.canAssignTask(ChatMemberEntity.ROLE_MEMBER, true, false));
        assertFalse(GroupRbacPolicy.canAssignTask(ChatMemberEntity.ROLE_MEMBER, false, true));
        assertTrue(GroupRbacPolicy.canAssignTask(ChatMemberEntity.ROLE_MODERATOR, true, true));
        assertTrue(GroupRbacPolicy.canAssignTask(ChatMemberEntity.ROLE_OWNER, false, true));
        assertFalse(GroupRbacPolicy.canAssignTask(null, false, false));
        assertTrue(GroupRbacPolicy.canToggleAdminOnlyTasks(ChatMemberEntity.ROLE_OWNER));
        assertFalse(GroupRbacPolicy.canToggleAdminOnlyTasks(ChatMemberEntity.ROLE_MODERATOR));
    }
}
