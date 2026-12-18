package com.sdmu.kb.admin;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sdmu.kb.auth.LoginUser;
import com.sdmu.kb.chat.QaRecord;
import com.sdmu.kb.chat.QaRecordRepository;
import com.sdmu.kb.common.CsvUtils;
import com.sdmu.kb.document.DocumentService;
import com.sdmu.kb.document.DocumentView;
import com.sdmu.kb.document.IndexService;
import com.sdmu.kb.document.KbChunkRepository;
import com.sdmu.kb.document.KbDocumentRepository;
import com.sdmu.kb.dto.AdminOverview;
import com.sdmu.kb.dto.HotQuestionView;
import com.sdmu.kb.dto.QaRecordView;
import com.sdmu.kb.dto.SourceRef;
import com.sdmu.kb.user.Department;
import com.sdmu.kb.user.DepartmentRepository;
import com.sdmu.kb.user.User;
import com.sdmu.kb.user.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import com.sdmu.kb.common.BusinessException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 管理端统计、问答记录与文档管理服务。
 */
@Service
@RequiredArgsConstructor
public class AdminService {

    private final UserRepository userRepository;
    private final DepartmentRepository departmentRepository;
    private final KbDocumentRepository documentRepository;
    private final KbChunkRepository chunkRepository;
    private final QaRecordRepository qaRecordRepository;
    private final DocumentService documentService;
    private final IndexService indexService;
    private final ObjectMapper objectMapper;

    public AdminOverview overview() {
        Map<Long, User> users = userMap();
        Map<Long, String> departments = departmentMap();
        long todayQuestions = qaRecordRepository.countByCreatedAtAfter(LocalDate.now().atStartOfDay());
        List<HotQuestionView> hot = hotQuestions(30, 5);
        List<QaRecordView> recent = qaRecordRepository.findTop5ByOrderByCreatedAtDesc().stream()
                .map(record -> toView(record, users, departments))
                .toList();
        return new AdminOverview(
                userRepository.count(),
                documentRepository.countByStatusNot(com.sdmu.kb.document.DocumentStatus.ARCHIVED),
                chunkRepository.count(),
                todayQuestions,
                qaRecordRepository.count(),
                documentRepository.countByParseStatus(com.sdmu.kb.document.ParseStatus.FAILED),
                hot,
                recent
        );
    }

    public List<QaRecordView> records(String keyword) {
        Map<Long, User> users = userMap();
        Map<Long, String> departments = departmentMap();
        String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        return qaRecordRepository.findTop200ByOrderByCreatedAtDesc().stream()
                .filter(record -> kw.isEmpty()
                        || record.getQuestion().toLowerCase(Locale.ROOT).contains(kw))
                .map(record -> toView(record, users, departments))
                .toList();
    }

    public List<HotQuestionView> hotQuestions(int days, int limit) {
        LocalDateTime since = LocalDateTime.now().minusDays(Math.max(days, 1));
        return qaRecordRepository.findHotQuestions(since, limit).stream()
                .map(row -> new HotQuestionView(String.valueOf(row[0]), ((Number) row[1]).longValue()))
                .toList();
    }

    public List<DocumentView> documents(String keyword, Long departmentId, String status) {
        return documentService.listAll(keyword, departmentId, status);
    }

    public DocumentView changeDocumentStatus(Long id, boolean enabled) {
        return documentService.changeStatus(id, enabled);
    }

    public List<DocumentView> versions(Long id, LoginUser admin) {
        return documentService.versions(id, admin);
    }

    public int reindexAll() {
        return indexService.reindexAll();
    }

    public byte[] exportCsv(String keyword) {
        Map<Long, User> users = userMap();
        Map<Long, String> departments = departmentMap();
        String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[]{"提问时间", "工号", "姓名", "部门", "问题", "解答", "引用文档", "耗时(ms)"});
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        List<QaRecord> records = qaRecordRepository.findAll(Sort.by(Sort.Direction.DESC, "createdAt"));
        for (QaRecord record : records) {
            if (!kw.isEmpty() && !record.getQuestion().toLowerCase(Locale.ROOT).contains(kw)) {
                continue;
            }
            User user = users.get(record.getUserId());
            rows.add(new String[]{
                    record.getCreatedAt().format(formatter),
                    user == null ? "" : user.getLoginId(),
                    user == null ? "已删除用户" : user.getName(),
                    departments.getOrDefault(record.getDepartmentId(), "未知部门"),
                    record.getQuestion(),
                    record.getAnswer(),
                    sourceNames(record.getSourcesJson()),
                    String.valueOf(record.getLatencyMs())
            });
        }
        return CsvUtils.toCsv(rows);
    }

    private QaRecordView toView(QaRecord record, Map<Long, User> users, Map<Long, String> departments) {
        User user = users.get(record.getUserId());
        return new QaRecordView(
                record.getId(),
                record.getSessionId(),
                user == null ? "-" : user.getLoginId(),
                user == null ? "已删除用户" : user.getName(),
                departments.getOrDefault(record.getDepartmentId(), "未知部门"),
                record.getQuestion(),
                record.getAnswer(),
                parseSources(record.getSourcesJson()),
                record.getLatencyMs(),
                record.getCreatedAt()
        );
    }

    private List<SourceRef> parseSources(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<SourceRef>>() {
            });
        } catch (Exception e) {
            return List.of();
        }
    }

    private String sourceNames(String json) {
        return parseSources(json).stream()
                .map(SourceRef::documentName)
                .distinct()
                .reduce((a, b) -> a + "；" + b)
                .orElse("");
    }

    private Map<Long, User> userMap() {
        return userRepository.findAll().stream()
                .collect(Collectors.toMap(User::getId, u -> u, (a, b) -> a, LinkedHashMap::new));
    }

    private Map<Long, String> departmentMap() {
        return departmentRepository.findAll().stream()
                .collect(Collectors.toMap(Department::getId, Department::getName,
                        (a, b) -> a, LinkedHashMap::new));
    }

    public void assertAdmin(LoginUser user) {
        if (!user.isAdmin()) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "无权访问该功能");
        }
    }
}
