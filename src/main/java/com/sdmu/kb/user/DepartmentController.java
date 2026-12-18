package com.sdmu.kb.user;

import com.sdmu.kb.common.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Comparator;
import java.util.List;

/**
 * 部门字典接口，供上传和管理筛选使用。
 */
@RestController
@RequestMapping("/api/departments")
@RequiredArgsConstructor
public class DepartmentController {

    private final DepartmentRepository departmentRepository;

    @GetMapping
    public ApiResponse<List<DepartmentView>> list() {
        List<DepartmentView> views = departmentRepository.findAll().stream()
                .sorted(Comparator.comparing(Department::getId))
                .map(d -> new DepartmentView(d.getId(), d.getCode(), d.getName()))
                .toList();
        return ApiResponse.ok(views);
    }

    public record DepartmentView(Long id, String code, String name) {
    }
}
