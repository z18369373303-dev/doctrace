package com.sdmu.kb.dto;

import com.sdmu.kb.document.DocumentSlice;

/**
 * 问答引用来源，带物理出处溯源 + 切片类型标记。
 */
public record SourceRef(
        /** 序号（1 开始） */
        int index,
        Long documentId,
        String documentName,
        int chunkIndex,
        double score,
        String snippet,
        /** 召回来源：vector / bm25 / hybrid */
        String retrievalMethod,
        /** RRF 融合分（hybrid 时有效） */
        double rrfScore,
        /** 原始文件物理页码（PDF 从 1 开始；DOCX/TXT 为 0） */
        int pageIndex,
        /** 该片段归属的章节/标题（可为 null） */
        String heading,
        /** 切片类型：paragraph / table / code_block（可为 null） */
        String sliceType,
        /** segmentId —— 前端点"查看原文"时用它拉完整内容（可以为 null 表示旧数据） */
        String segmentId
) {
    public SourceRef(int index, Long documentId, String documentName,
                     int chunkIndex, double score, String snippet) {
        this(index, documentId, documentName, chunkIndex, score, snippet,
                "vector", 0.0, 0, null, null, null);
    }

    /** 兼容旧 11 参数构造（segmentId=null） */
    public SourceRef(int index, Long documentId, String documentName,
                     int chunkIndex, double score, String snippet,
                     String retrievalMethod, double rrfScore,
                     int pageIndex, String heading, String sliceType) {
        this(index, documentId, documentName, chunkIndex, score, snippet,
                retrievalMethod, rrfScore, pageIndex, heading, sliceType, null);
    }

    /** 拼接友好的"出处"，如「数据库原理.pdf 第 3 页 · 3.2 关系代数（表格）」 */
    public String sourceLocation() {
        StringBuilder sb = new StringBuilder();
        if (pageIndex > 0) sb.append("第 ").append(pageIndex).append(" 页");
        if (heading != null && !heading.isBlank()) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(heading);
        }
        if (DocumentSlice.SliceType.TABLE.equals(sliceType)) {
            if (sb.length() > 0) sb.append(" ");
            sb.append("（表格）");
        } else if (DocumentSlice.SliceType.CODE_BLOCK.equals(sliceType)) {
            if (sb.length() > 0) sb.append(" ");
            sb.append("（代码块）");
        }
        return sb.toString();
    }
}
