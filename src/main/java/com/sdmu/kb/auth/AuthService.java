package com.sdmu.kb.auth;

import com.sdmu.kb.common.BusinessException;
import com.sdmu.kb.user.User;
import com.sdmu.kb.user.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 登录认证与账号服务。
 */
@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordHasher passwordHasher;

    /**
     * 学号/账号登录。
     */
    @Transactional(readOnly = true)
    public LoginUser login(String loginId, String rawPassword) {
        String normalized = loginId == null ? "" : loginId.trim();
        User user = userRepository.findByLoginId(normalized)
                .orElseThrow(() -> new BusinessException(HttpStatus.UNAUTHORIZED, "学号或密码错误"));
        if (user.getStatus() != 1) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "账号已被停用，请联系管理员");
        }
        if (!passwordHasher.matches(rawPassword, user.getPasswordHash())) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "学号或密码错误");
        }
        return user.toLoginUser();
    }

    /**
     * 学生自助注册，默认分配 EMPLOYEE 角色和个人知识库（department_id=1 示例部门）。
     */
    @Transactional
    public LoginUser register(RegisterRequest request) {
        String loginId = request.loginId().trim();
        if (userRepository.existsByLoginId(loginId)) {
            throw new BusinessException(HttpStatus.CONFLICT, "学号已被注册");
        }
        User user = new User();
        user.setLoginId(loginId);
        user.setStudentId(loginId);
        user.setName(request.name().trim());
        user.setEmail(request.email() == null ? null : request.email().trim());
        user.setPasswordHash(passwordHasher.hash(request.password()));
        user.setRole(Role.EMPLOYEE);
        user.setDepartmentId(1L);     // 默认归入"研发部"作为个人知识库
        user.setDailyQuestionLimit(50);
        user.setStatus(1);
        return userRepository.save(user).toLoginUser();
    }

    /**
     * 修改个人资料（姓名、邮箱）。
     */
    @Transactional
    public LoginUser updateProfile(Long userId, UpdateProfileRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "账号不存在"));
        if (request.name() != null && !request.name().isBlank()) {
            user.setName(request.name().trim());
        }
        if (request.email() != null) {
            user.setEmail(request.email().isBlank() ? null : request.email().trim());
        }
        return userRepository.save(user).toLoginUser();
    }

    /**
     * 修改密码，需验证原密码。
     */
    @Transactional
    public void changePassword(Long userId, ChangePasswordRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "账号不存在"));
        if (!passwordHasher.matches(request.oldPassword(), user.getPasswordHash())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "当前密码错误");
        }
        user.setPasswordHash(passwordHasher.hash(request.newPassword()));
        userRepository.save(user);
    }
}
