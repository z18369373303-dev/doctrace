package com.sdmu.kb.admin;

import com.sdmu.kb.common.ApiResponse;
import com.sdmu.kb.dto.UserView;
import com.sdmu.kb.auth.RequireRole;
import com.sdmu.kb.auth.Role;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 管理员用户管理接口：列表、启停、删除、重置密码。
 */
@RestController
@RequestMapping("/api/admin/users")
@RequireRole(Role.ADMIN)
@RequiredArgsConstructor
public class AdminUserController {

    private final AdminUserService adminUserService;

    @GetMapping
    public ApiResponse<List<UserView>> list(
            @RequestParam(value = "keyword", required = false) String keyword) {
        return ApiResponse.ok(adminUserService.list(keyword));
    }

    @PatchMapping("/{id}/status")
    public ApiResponse<UserView> setStatus(@PathVariable Long id,
                                           @RequestBody Map<String, Integer> body) {
        int status = body.getOrDefault("status", 1);
        return ApiResponse.ok(adminUserService.setStatus(id, status));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        adminUserService.delete(id);
        return ApiResponse.ok("已删除", null);
    }

    @PostMapping("/{id}/reset-password")
    public ApiResponse<String> resetPassword(@PathVariable Long id) {
        String temp = adminUserService.resetPassword(id);
        return ApiResponse.ok("密码已重置", temp);
    }
}
