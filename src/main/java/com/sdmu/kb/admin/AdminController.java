package com.sdmu.kb.admin;

import com.sdmu.kb.auth.AuthContext;
import com.sdmu.kb.auth.LoginUser;
import com.sdmu.kb.auth.RequireRole;
import com.sdmu.kb.auth.Role;
import com.sdmu.kb.common.ApiResponse;
import com.sdmu.kb.document.DocumentView;
import com.sdmu.kb.dto.AdminOverview;
import com.sdmu.kb.dto.HotQuestionView;
import com.sdmu.kb.dto.QaRecordView;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

/**
 * 管理端接口：数据看板、文档管理、全局问答记录、高频问题与导出。
 */
@RestController
@RequestMapping("/api/admin")
@RequireRole(Role.ADMIN)
@RequiredArgsConstructor
public class AdminController {

    private final AdminService adminService;

    @GetMapping("/overview")
    public ApiResponse<AdminOverview> overview() {
        return ApiResponse.ok(adminService.overview());
    }

    @GetMapping("/documents")
    public ApiResponse<List<DocumentView>> documents(
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "departmentId", required = false) Long departmentId,
            @RequestParam(value = "status", required = false) String status) {
        return ApiResponse.ok(adminService.documents(keyword, departmentId, status));
    }

    @PatchMapping("/documents/{id}/status")
    public ApiResponse<DocumentView> changeStatus(@PathVariable Long id,
                                                  @RequestBody StatusRequest request,
                                                  HttpSession session) {
        LoginUser user = AuthContext.require(session);
        adminService.assertAdmin(user);
        return ApiResponse.ok(adminService.changeDocumentStatus(id, request.enabled()));
    }

    @GetMapping("/documents/{id}/versions")
    public ApiResponse<List<DocumentView>> versions(@PathVariable Long id, HttpSession session) {
        return ApiResponse.ok(adminService.versions(id, AuthContext.require(session)));
    }

    @GetMapping("/qa-records")
    public ApiResponse<List<QaRecordView>> records(
            @RequestParam(value = "keyword", required = false) String keyword) {
        return ApiResponse.ok(adminService.records(keyword));
    }

    @GetMapping("/hot-questions")
    public ApiResponse<List<HotQuestionView>> hotQuestions(
            @RequestParam(value = "days", defaultValue = "30") int days,
            @RequestParam(value = "limit", defaultValue = "10") int limit) {
        return ApiResponse.ok(adminService.hotQuestions(days, limit));
    }

    @PostMapping("/reindex")
    public ApiResponse<Integer> reindex() {
        return ApiResponse.ok("索引重建完成", adminService.reindexAll());
    }

    @GetMapping("/qa-records/export")
    public ResponseEntity<byte[]> export(
            @RequestParam(value = "keyword", required = false) String keyword) {
        byte[] content = adminService.exportCsv(keyword);
        String filename = URLEncoder.encode("全局问答记录_" + LocalDate.now() + ".csv", StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + filename)
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(content);
    }

    public record StatusRequest(boolean enabled) {
    }
}
