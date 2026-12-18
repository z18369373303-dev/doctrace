package com.sdmu.kb.admin;

import com.sdmu.kb.auth.PasswordHasher;
import com.sdmu.kb.auth.Role;
import com.sdmu.kb.common.BusinessException;
import com.sdmu.kb.dto.UserView;
import com.sdmu.kb.user.Department;
import com.sdmu.kb.user.User;
import com.sdmu.kb.user.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 管理员用户管理服务：列表、启停、删除、重置密码。
 */
@Service
@RequiredArgsConstructor
public class AdminUserService {

    private final UserRepository userRepository;
    private final com.sdmu.kb.user.DepartmentRepository departmentRepository;
    private final PasswordHasher passwordHasher;

    public List<UserView> list(String keyword) {
        Map<Long, String> departments = departmentRepository.findAll().stream()
                .collect(Collectors.toMap(Department::getId, Department::getName, (a, b) -> a, LinkedHashMap::new));
        String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        return userRepository.findAllByOrderByIdAsc().stream()
                .filter(u -> kw.isEmpty()
                        || u.getLoginId().toLowerCase(Locale.ROOT).contains(kw)
                        || u.getName().toLowerCase(Locale.ROOT).contains(kw)
                        || (u.getStudentId() != null && u.getStudentId().toLowerCase(Locale.ROOT).contains(kw))
                        || (u.getEmail() != null && u.getEmail().toLowerCase(Locale.ROOT).contains(kw)))
                .map(u -> toView(u, departments))
                .toList();
    }

    public UserView setStatus(Long id, int status) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "账号不存在"));
        user.setStatus(status);
        userRepository.save(user);
        return toView(user, departmentNames());
    }

    public void delete(Long id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "账号不存在"));
        if (user.getRole() == Role.ADMIN && userRepository.countByRole(Role.ADMIN) <= 1) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "不能删除最后一个管理员账号");
        }
        userRepository.delete(user);
    }

    public String resetPassword(Long id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "账号不存在"));
        String temp = "Temp" + System.currentTimeMillis() % 100000;
        user.setPasswordHash(passwordHasher.hash(temp));
        userRepository.save(user);
        return temp;
    }

    private UserView toView(User u, Map<Long, String> departments) {
        return new UserView(u.getId(), u.getLoginId(), u.getStudentId(), u.getName(), u.getEmail(),
                u.getRole(), u.getDepartmentId(),
                departments.getOrDefault(u.getDepartmentId(), "未知"),
                u.getDailyQuestionLimit(), u.getStatus(), u.getCreatedAt());
    }

    private Map<Long, String> departmentNames() {
        return departmentRepository.findAll().stream()
                .collect(Collectors.toMap(Department::getId, Department::getName, (a, b) -> a, LinkedHashMap::new));
    }
}
