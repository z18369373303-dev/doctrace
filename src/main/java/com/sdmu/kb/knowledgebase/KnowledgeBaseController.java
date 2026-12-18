package com.sdmu.kb.knowledgebase;

import com.sdmu.kb.auth.AuthContext;
import com.sdmu.kb.auth.LoginUser;
import com.sdmu.kb.common.ApiResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 知识库管理接口。
 */
@RestController
@RequestMapping("/api/kb")
@RequiredArgsConstructor
public class KnowledgeBaseController {

    private final KnowledgeBaseService service;

    @PostMapping
    public ApiResponse<KnowledgeBase> create(@Valid @RequestBody CreateKbRequest request, HttpSession session) {
        LoginUser user = AuthContext.require(session);
        return ApiResponse.ok("知识库已创建", service.create(user, request));
    }

    @GetMapping
    public ApiResponse<List<KnowledgeBase>> list(HttpSession session) {
        LoginUser user = AuthContext.require(session);
        return ApiResponse.ok(service.listVisible(user));
    }

    @GetMapping("/{id}")
    public ApiResponse<KnowledgeBase> get(@PathVariable Long id, HttpSession session) {
        LoginUser user = AuthContext.require(session);
        return ApiResponse.ok(service.get(id, user));
    }

    @PutMapping("/{id}")
    public ApiResponse<KnowledgeBase> update(@PathVariable Long id,
                                            @Valid @RequestBody UpdateKbRequest request,
                                            HttpSession session) {
        LoginUser user = AuthContext.require(session);
        return ApiResponse.ok("知识库已更新", service.update(id, user, request));
    }

    @PostMapping("/{id}/archive")
    public ApiResponse<Void> archive(@PathVariable Long id, HttpSession session) {
        LoginUser user = AuthContext.require(session);
        service.archive(id, user);
        return ApiResponse.ok("已归档", null);
    }

    @GetMapping("/{id}/members")
    public ApiResponse<List<KbPermission>> members(@PathVariable Long id, HttpSession session) {
        LoginUser user = AuthContext.require(session);
        return ApiResponse.ok(service.members(id, user));
    }

    @PostMapping("/{id}/members")
    public ApiResponse<Void> addMember(@PathVariable Long id,
                                       @Valid @RequestBody AddMemberRequest request,
                                       HttpSession session) {
        LoginUser user = AuthContext.require(session);
        service.addMember(id, user, request);
        return ApiResponse.ok("成员已加入", null);
    }

    @DeleteMapping("/{id}/members/{userId}")
    public ApiResponse<Void> removeMember(@PathVariable Long id, @PathVariable Long userId, HttpSession session) {
        LoginUser user = AuthContext.require(session);
        service.removeMember(id, user, userId);
        return ApiResponse.ok("成员已移除", null);
    }
}
