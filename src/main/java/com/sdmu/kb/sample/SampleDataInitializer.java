package com.sdmu.kb.sample;

import com.sdmu.kb.auth.LoginUser;
import com.sdmu.kb.auth.Role;
import com.sdmu.kb.config.AppProperties;
import com.sdmu.kb.document.DocumentService;
import com.sdmu.kb.document.KbDocumentRepository;
import com.sdmu.kb.user.Department;
import com.sdmu.kb.user.DepartmentRepository;
import com.sdmu.kb.user.User;
import com.sdmu.kb.user.UserRepository;
import com.sdmu.kb.auth.PasswordHasher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 初始化校园知识库示例数据：部门、演示账号。
 * 示例课程文档由管理员手动上传，或在 sample-data-enabled=true 时从 resources/samples/ 导入。
 */
@Slf4j
@Component
@Order(2)
@RequiredArgsConstructor
public class SampleDataInitializer implements ApplicationRunner {

    @org.springframework.beans.factory.annotation.Value("${doctrace.demo:false}")
    private boolean demo;

    private final UserRepository userRepository;
    private final DepartmentRepository departmentRepository;
    private final KbDocumentRepository documentRepository;
    private final PasswordHasher passwordHasher;
    private final DocumentService documentService;
    private final AppProperties properties;

    @Override
    public void run(ApplicationArguments args) throws Exception {
        seedDepartments();
        if (!demo) return;
        User admin = seedUsers();
        if (properties.isSampleDataEnabled() && documentRepository.count() == 0) {
            seedDocuments(admin);
        }
    }

    private void seedDepartments() {
        List<Department> departments = List.of(
                new Department(0L, "ALL", "全公司"),
                new Department(1L, "RD", "研发部"),
                new Department(2L, "MKT", "市场部"),
                new Department(3L, "HR", "人力资源部"),
                new Department(4L, "FIN", "财务部")
        );
        for (Department department : departments) {
            if (!departmentRepository.existsById(department.getId())) {
                departmentRepository.save(department);
            }
        }
    }

    private User seedUsers() {
        User admin = createUserIfAbsent("admin", "系统管理员", java.util.UUID.randomUUID().toString(),
                Role.ADMIN, 0L, 999);
        createUserIfAbsent("1001", "示例学生甲", java.util.UUID.randomUUID().toString(), Role.EMPLOYEE, 1L, 50);
        createUserIfAbsent("1002", "示例学生乙", java.util.UUID.randomUUID().toString(), Role.EMPLOYEE, 2L, 50);
        createUserIfAbsent("1003", "示例学生丙", java.util.UUID.randomUUID().toString(), Role.EMPLOYEE, 3L, 50);
        createUserIfAbsent("1004", "示例学生丁", java.util.UUID.randomUUID().toString(), Role.EMPLOYEE, 4L, 50);
        return admin;
    }

    private User createUserIfAbsent(String loginId, String name, String rawPassword,
                                    Role role, Long departmentId, int limit) {
        return userRepository.findByLoginId(loginId).orElseGet(() -> {
            User user = new User();
            user.setLoginId(loginId);
            user.setName(name);
            user.setPasswordHash(passwordHasher.hash(rawPassword));
            user.setRole(role);
            user.setDepartmentId(departmentId);
            user.setDailyQuestionLimit(limit);
            user.setStatus(1);
            log.info("本地示例账号已创建");
            return userRepository.save(user);
        });
    }

    private void seedDocuments(User admin) {
        LoginUser uploader = new LoginUser(admin.getId(), admin.getLoginId(), admin.getName(),
                admin.getEmail(), admin.getRole(), admin.getDepartmentId(), admin.getDailyQuestionLimit());
        importSample(uploader, "员工手册", 0L, "员工手册.txt");
        importSample(uploader, "研发规范与代码评审制度", 1L, "研发规范与代码评审制度.txt");
        importSample(uploader, "差旅报销管理制度", 4L, "差旅报销管理制度.txt");
        importSample(uploader, "市场部客户接待管理办法", 2L, "市场部客户接待管理办法.txt");
        importSample(uploader, "信息安全与数据保密规范", 0L, "信息安全与数据保密规范.txt");
    }

    private void importSample(LoginUser uploader, String title, Long departmentId, String fileName) {
        try {
            ClassPathResource resource = new ClassPathResource("samples/" + fileName);
            if (!resource.exists()) {
                log.warn("示例文档不存在：{}", fileName);
                return;
            }
            String content = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            documentService.importSample(uploader, title, departmentId, fileName, content);
        } catch (Exception e) {
            log.warn("示例文档《{}》导入失败：{}", title, e.getMessage());
        }
    }
}
