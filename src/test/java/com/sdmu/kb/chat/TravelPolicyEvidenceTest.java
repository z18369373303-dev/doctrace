package com.sdmu.kb.chat;

import com.sdmu.kb.auth.LoginUser;
import com.sdmu.kb.auth.Role;
import com.sdmu.kb.dto.AskRequest;
import com.sdmu.kb.dto.AskResponse;
import com.sdmu.kb.user.User;
import com.sdmu.kb.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:policy_review;MODE=MySQL;DATABASE_TO_LOWER=TRUE",
        "spring.jpa.hibernate.ddl-auto=create-drop", "doctrace.demo=true", "app.ai.provider=local", "app.sample-data-enabled=false", "app.cache.redis-enabled=false",
        "logging.level.com.sdmu.kb.sample=OFF"
})
@ActiveProfiles("h2")
class TravelPolicyEvidenceTest {
    @TempDir static Path uploads;

    @DynamicPropertySource
    static void useTemporaryStorage(DynamicPropertyRegistry registry) {
        registry.add("app.storage-dir", () -> uploads.toString());
    }

    @Autowired ChatService service;
    @Autowired UserRepository users;

    @Autowired com.sdmu.kb.knowledgebase.KnowledgeBaseService kbs;
    @Autowired com.sdmu.kb.document.DocumentService docs;
    @Autowired com.sdmu.kb.document.KbDocumentRepository repo;
    @Autowired com.sdmu.kb.evaluation.BenchmarkEvaluator eval;
    record Case(String question, String evidence) {}

    @Test
    void compareVisibleExtractsWithTravelPolicy() throws Exception {
        List<Case> cases = List.of(
                new Case("跨省出差还需要谁批准？", "还需分管副总经理审批"),
                new Case("去上海出差，住宿一晚最多报多少？", "一线城市每晚上限 500 元"),
                new Case("其他城市住宿费的上限是多少？", "其他城市每晚上限 300 元"),
                new Case("出差坐高铁应当买什么席别？", "高铁二等座"),
                new Case("自驾出差还能报市内交通费吗？", "不再报销市内交通费"),
                new Case("下午出发，餐补按几天算？", "下午出发按半天计算"),
                new Case("客户已经安排用餐了，还发餐补吗？", "不再重复发放餐补"),
                new Case("出差结束多久要提交报销单？", "出差结束后 15 个工作日内"),
                new Case("电子发票报销时要传什么文件？", "电子发票需上传 PDF 原件"),
                new Case("财务审核通过后多久能收到款？", "出纳一般在 5 个工作日内完成付款"));
        var employee = employee("1004");
        var kb=kbs.create(employee,new com.sdmu.kb.knowledgebase.CreateKbRequest("评测资料",null,null,null));
        String[] titles={"差旅报销管理制度","市场部客户接待管理办法","信息安全与数据保密规范","研发规范与代码评审制度","员工手册"};
        String[] queries={"跨省出差还需要谁批准？","电子发票报销时要传什么文件？","接待客户来访提前多久申请？","客户接待预算超过多少需要额外审批？","密码多久换一次？","账号密码最少几位？","分支管理有哪些类型？","develop 分支是做什么的？","公司几点上班？","午休有多长？"};
        var suite=new java.util.ArrayList<com.sdmu.kb.evaluation.BenchmarkEvaluator.BenchmarkCase>();
        for(int i=0;i<5;i++){
            String title=titles[i];
            var file=new org.springframework.core.io.ClassPathResource("samples/"+title+".txt");
            docs.importSample(employee,title,kb.getId(),title+".txt",file.getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
            var id=repo.findAll().stream().filter(d->title.equals(d.getTitle())).findFirst().orElseThrow().getId();
            for(int j=2*i;j<2*i+2;j++)suite.add(new com.sdmu.kb.evaluation.BenchmarkEvaluator.BenchmarkCase(queries[j],List.of(id),title));
        }
        for(int n:new int[]{1,3})eval.runSuite(suite,employee,n).modeMetrics.forEach((mode,m)->System.out.printf("RESULT top=%d mode=%s hit=%.3f mrr=%.3f%n",n,mode,m.recallAtN,m.mrr));
        int retrieved = 0;
        int visible = 0;
        for (var item : cases) {
            AskResponse result = service.ask(employee, new AskRequest(null, item.question()));
            boolean found = result.sources().stream().anyMatch(s -> s.documentName().equals("差旅报销管理制度"));
            boolean supported = result.answer().lines().anyMatch(line ->
                    line.contains("《差旅报销管理制度》") && line.contains(item.evidence()));
            if (found) retrieved++;
            if (supported) visible++;
            System.out.printf("POLICY_CASE %s | mode=%s document=%b visibleEvidence=%b%n",
                    item.question(), result.mode(), found, supported);
        }
        System.out.printf("POLICY_TOTAL questions=%d retrieved=%d visibleEvidence=%d%n", cases.size(), retrieved, visible);
        assertTrue(retrieved > 0);
        LoginUser peer = new LoginUser(98765L, "peer", "Peer", null, Role.EMPLOYEE, employee.departmentId(), 50);
        for (var row : eval.evaluate(cases.get(0).question(), suite.get(0).expectedDocIds(), peer, 5).values()) {
            assertFalse(row.recallAtN);
        }
        var otherDepartment = service.ask(employee("1001"), new AskRequest(null, cases.get(0).question()));
        assertTrue(otherDepartment.sources().stream().noneMatch(s -> s.documentName().equals("差旅报销管理制度")));
        assertFalse(otherDepartment.answer().contains("还需分管副总经理审批"));
    }

    private LoginUser employee(String login) {
        User user = users.findByLoginId(login).orElseThrow();
        return new LoginUser(user.getId(), login, user.getName(), user.getEmail(), Role.EMPLOYEE, user.getDepartmentId(), 50);
    }
}
