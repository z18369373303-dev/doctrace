package com.sdmu.kb.knowledgebase;

import com.sdmu.kb.auth.LoginUser;
import com.sdmu.kb.common.BusinessException;
import com.sdmu.kb.user.DepartmentRepository;
import com.sdmu.kb.user.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 知识库业务服务：创建、列表、成员管理、归档。
 */
@Service
@RequiredArgsConstructor
public class KnowledgeBaseService {

    private final KnowledgeBaseRepository knowledgeBaseRepository;
    private final KbPermissionRepository permissionRepository;
    private final UserRepository userRepository;
    private final DepartmentRepository departmentRepository;

    public KnowledgeBase create(LoginUser user, CreateKbRequest request) {
        KnowledgeBase kb = new KnowledgeBase();
        kb.setName(request.name().trim());
        kb.setDescription(request.description() == null ? null : request.description().trim());
        kb.setScope(request.scope() == null ? KnowledgeBase.Scope.PRIVATE : request.scope());
        kb.setCourseName(request.courseName() == null ? null : request.courseName().trim());
        kb.setOwnerUserId(user.id());
        kb.setDepartmentId(user.departmentId());
        kb.setMemberCount(1);
        kb.setStatus(KnowledgeBase.Status.ACTIVE);
        KnowledgeBase saved = knowledgeBaseRepository.save(kb);

        KbPermission ownerPerm = new KbPermission();
        ownerPerm.setKnowledgeBaseId(saved.getId());
        ownerPerm.setUserId(user.id());
        ownerPerm.setRole(KbPermission.Role.OWNER);
        permissionRepository.save(ownerPerm);

        // 由所有者显式添加成员。
        return saved;
    }

    public List<KnowledgeBase> listVisible(LoginUser user) {
        if (user.isAdmin()) {
            return knowledgeBaseRepository.findAll().stream()
                    .filter(kb -> kb.getStatus() != KnowledgeBase.Status.ARCHIVED)
                    .toList();
        }
        return knowledgeBaseRepository.findVisibleTo(user.id());
    }

    public KnowledgeBase get(Long id, LoginUser user) {
        KnowledgeBase kb = knowledgeBaseRepository.findByIdAndStatusNot(id, KnowledgeBase.Status.ARCHIVED)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "知识库不存在"));
        assertCanView(kb, user);
        return kb;
    }

    public KnowledgeBase update(Long id, LoginUser user, UpdateKbRequest request) {
        KnowledgeBase kb = knowledgeBaseRepository.findById(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "知识库不存在"));
        assertCanEdit(kb, user);
        if (request.name() != null) kb.setName(request.name().trim());
        if (request.description() != null) kb.setDescription(request.description().trim());
        if (request.courseName() != null) kb.setCourseName(request.courseName().trim());
        kb.setUpdatedAt(LocalDateTime.now());
        return knowledgeBaseRepository.save(kb);
    }

    @Transactional
    public void archive(Long id, LoginUser user) {
        KnowledgeBase kb = knowledgeBaseRepository.findById(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "知识库不存在"));
        assertCanEdit(kb, user);
        if (kb.getId() == 1) {
            throw new BusinessException("公共知识库不可归档");
        }
        kb.setStatus(KnowledgeBase.Status.ARCHIVED);
        kb.setUpdatedAt(LocalDateTime.now());
        knowledgeBaseRepository.save(kb);
    }

    @Transactional
    public void addMember(Long kbId, LoginUser operator, AddMemberRequest request) {
        KnowledgeBase kb = knowledgeBaseRepository.findById(kbId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "知识库不存在"));
        assertCanEdit(kb, operator);
        userRepository.findById(request.userId())
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "用户不存在"));
        KbPermission perm = permissionRepository.findByKnowledgeBaseIdAndUserId(kbId, request.userId())
                .orElse(new KbPermission());
        perm.setKnowledgeBaseId(kbId);
        perm.setUserId(request.userId());
        perm.setRole(request.role() == null ? KbPermission.Role.VIEWER : request.role());
        permissionRepository.save(perm);

        List<KbPermission> all = permissionRepository.findByKnowledgeBaseId(kbId);
        kb.setMemberCount(all.size());
        knowledgeBaseRepository.save(kb);
    }

    @Transactional
    public void removeMember(Long kbId, LoginUser operator, Long userId) {
        KnowledgeBase kb = knowledgeBaseRepository.findById(kbId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "知识库不存在"));
        assertCanEdit(kb, operator);
        Optional<KbPermission> existing = permissionRepository.findByKnowledgeBaseIdAndUserId(kbId, userId);
        if (existing.isPresent()) {
            if (existing.get().getRole() == KbPermission.Role.OWNER) {
                throw new BusinessException("不能移除创建者");
            }
            permissionRepository.delete(existing.get());
            kb.setMemberCount(permissionRepository.findByKnowledgeBaseId(kbId).size());
            knowledgeBaseRepository.save(kb);
        }
    }

    public List<KbPermission> members(Long kbId, LoginUser user) {
        KnowledgeBase kb = knowledgeBaseRepository.findByIdAndStatusNot(kbId, KnowledgeBase.Status.ARCHIVED)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "知识库不存在"));
        assertCanView(kb, user);
        return permissionRepository.findByKnowledgeBaseId(kbId);
    }

    /** 用户是否有权看这个知识库 */
    public boolean canView(KnowledgeBase kb, LoginUser user) {
        if (user.isAdmin()) return true;
        if (kb.getOwnerUserId().equals(user.id())) return true;
        if (kb.getScope() == KnowledgeBase.Scope.COURSE && kb.getDepartmentId() == 0L) return true;
        return permissionRepository.existsByKnowledgeBaseIdAndUserIdAndRoleIn(
                kb.getId(), user.id(), List.of(KbPermission.Role.OWNER, KbPermission.Role.EDITOR, KbPermission.Role.VIEWER));
    }

    public boolean canEdit(KnowledgeBase kb, LoginUser user) {
        if (user.isAdmin()) return true;
        return permissionRepository.existsByKnowledgeBaseIdAndUserIdAndRoleIn(
                kb.getId(), user.id(), List.of(KbPermission.Role.OWNER, KbPermission.Role.EDITOR));
    }

    private void assertCanView(KnowledgeBase kb, LoginUser user) {
        if (!canView(kb, user)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "无权访问该知识库");
        }
    }

    private void assertCanEdit(KnowledgeBase kb, LoginUser user) {
        if (!canEdit(kb, user)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "无权修改该知识库");
        }
    }

    public List<Long> listVisibleIds(LoginUser user) {
        return listVisible(user).stream().map(KnowledgeBase::getId).toList();
    }

    public List<Long> listWritableIds(LoginUser user) {
        if (user.isAdmin()) {
            return knowledgeBaseRepository.findAll().stream().map(KnowledgeBase::getId).toList();
        }
        List<Long> result = new ArrayList<>();
        result.add(0L);
        result.addAll(knowledgeBaseRepository.findWritableTo(user.id()).stream().map(KnowledgeBase::getId).toList());
        return result;
    }
}
