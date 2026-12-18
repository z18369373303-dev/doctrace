package com.sdmu.kb.auth;

import com.sdmu.kb.common.ApiResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 登录、注册、登出与账号管理接口。
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/login")
    public ApiResponse<LoginUser> login(@Valid @RequestBody LoginRequest request, HttpSession session) {
        LoginUser user = authService.login(request.loginId(), request.password());
        session.setAttribute(AuthContext.SESSION_KEY, user);
        session.setMaxInactiveInterval(120 * 60);
        return ApiResponse.ok("登录成功", user);
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<LoginUser> register(@Valid @RequestBody RegisterRequest request, HttpSession session) {
        LoginUser user = authService.register(request);
        session.setAttribute(AuthContext.SESSION_KEY, user);
        session.setMaxInactiveInterval(120 * 60);
        return ApiResponse.ok("注册成功并已登录", user);
    }

    @PostMapping("/logout")
    public ApiResponse<Void> logout(HttpSession session) {
        session.invalidate();
        return ApiResponse.ok("已退出登录", null);
    }

    @GetMapping("/me")
    public ApiResponse<LoginUser> me(HttpSession session) {
        return ApiResponse.ok(AuthContext.require(session));
    }

    @PutMapping("/me")
    public ApiResponse<LoginUser> updateProfile(@Valid @RequestBody UpdateProfileRequest request,
                                                HttpSession session) {
        LoginUser current = AuthContext.require(session);
        LoginUser updated = authService.updateProfile(current.id(), request);
        session.setAttribute(AuthContext.SESSION_KEY, updated);
        return ApiResponse.ok("资料已更新", updated);
    }

    @PostMapping("/me/password")
    public ApiResponse<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request,
                                            HttpSession session) {
        LoginUser current = AuthContext.require(session);
        authService.changePassword(current.id(), request);
        return ApiResponse.ok("密码已修改", null);
    }
}
