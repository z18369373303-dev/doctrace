package com.sdmu.kb.document;

import com.sdmu.kb.auth.LoginUser;
import com.sdmu.kb.auth.Role;
import com.sdmu.kb.config.AppProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bm25Searcher 纯单元测试 —— 不需要 Spring 容器。
 * 测试：BM25 排序精确关键词优先 + canAccess 权限隔离三路径。
 */
class Bm25SearcherTest {

    private Bm25Searcher searcher;

    @BeforeEach
    void setUp() {
        searcher = new Bm25Searcher(new AppProperties(), null);
    }

    @Test
    void bm25RanksExactKeywordMatchFirst() {
        // 用老数据（knowledgeBaseId=null, departmentId=5）走 departmentId 兜底
        Bm25Searcher.SegmentMeta metaA = segmentMeta("seg-A", 0L, 5L);
        Bm25Searcher.SegmentMeta metaB = segmentMeta("seg-B", 0L, 5L);

        searcher.addSegment("seg-A",
                "ConcurrentHashMap 的并发实现，核心是 CAS + synchronized", metaA);
        searcher.addSegment("seg-B",
                "HashMap 的底层是数组加链表加红黑树", metaB);

        LoginUser dept5User = new LoginUser(1L, "t", "T", "t@t.com", Role.EMPLOYEE, 5L, 50);
        var hits = searcher.search("ConcurrentHashMap", dept5User, 5);

        assertFalse(hits.isEmpty(), "应该命中");
        assertEquals("seg-A", hits.get(0).segmentId(),
                "A 的精确命中应该排第一（ConcurrentHashMap 完全匹配）");
    }

    @Test
    void canAccess_returnsTrueForSameKb() {
        Bm25Searcher.SegmentMeta meta = segmentMeta("s1", 100L, 0L);
        LoginUser user = new LoginUser(1L, "u", "U", "u@u.com", Role.EMPLOYEE, 1L, 50);
        Set<Long> userKbs = Set.of(100L, 200L);
        assertTrue(Bm25Searcher.canAccess(meta, user, userKbs));
    }

    @Test
    void canAccess_returnsFalseForDifferentKb() {
        Bm25Searcher.SegmentMeta meta = segmentMeta("s1", 100L, 0L);
        LoginUser user = new LoginUser(1L, "u", "U", "u@u.com", Role.EMPLOYEE, 1L, 50);
        Set<Long> userKbs = Set.of(200L, 300L);
        assertFalse(Bm25Searcher.canAccess(meta, user, userKbs));
    }

    @Test
    void canAccess_fallsBackToDepartmentWhenKbIdNull() {
        // knowledgeBaseId=null（老数据），走 departmentId 兜底
        Bm25Searcher.SegmentMeta meta = segmentMeta("s1", null, 5L);
        LoginUser user = new LoginUser(1L, "u", "U", "u@u.com", Role.EMPLOYEE, 5L, 50);
        Set<Long> userKbs = Set.of();
        assertTrue(Bm25Searcher.canAccess(meta, user, userKbs));
    }

    @Test
    void canAccess_adminSeesEverything() {
        Bm25Searcher.SegmentMeta meta = segmentMeta("s1", 999L, 0L);
        LoginUser admin = new LoginUser(1L, "admin", "A", "a@a.com", Role.ADMIN, 0L, 9999);
        Set<Long> userKbs = Set.of();
        assertTrue(Bm25Searcher.canAccess(meta, admin, userKbs));
    }

    // ---- helpers ----
    private Bm25Searcher.SegmentMeta segmentMeta(String segId, Long kbId, Long deptId) {
        return new Bm25Searcher.SegmentMeta(
                segId,            // segmentId
                1L,               // documentId
                "doc.md",          // documentName
                kbId,             // knowledgeBaseId (可 null)
                deptId,           // departmentId
                0,                // chunkIndex
                "",               // text
                0,                // pageIndex
                null,             // heading
                "paragraph"       // sliceType
        );
    }
}
