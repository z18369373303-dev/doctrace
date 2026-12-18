package com.sdmu.kb.ai;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 离线降级用的轻量向量模型：基于中文字符二元组与英文单词的哈希向量。
 * 不依赖外部服务，保证未启动 Ollama 时系统仍可完成检索与演示。
 */
public class LocalHashEmbeddingModel implements EmbeddingModel {

    private final int dimension;

    public LocalHashEmbeddingModel(int dimension) {
        this.dimension = dimension;
    }

    @Override
    public Response<Embedding> embed(String text) {
        return Response.from(toEmbedding(text));
    }

    @Override
    public Response<Embedding> embed(TextSegment textSegment) {
        return embed(textSegment.text());
    }

    @Override
    public Response<List<Embedding>> embedAll(List<TextSegment> textSegments) {
        List<Embedding> embeddings = new ArrayList<>(textSegments.size());
        for (TextSegment segment : textSegments) {
            embeddings.add(toEmbedding(segment.text()));
        }
        return Response.from(embeddings);
    }

    @Override
    public int dimension() {
        return dimension;
    }

    @Override
    public String modelName() {
        return "local-hash-" + dimension;
    }

    private Embedding toEmbedding(String text) {
        float[] vector = new float[dimension];
        Map<String, Integer> terms = tokenize(text == null ? "" : text);
        for (Map.Entry<String, Integer> entry : terms.entrySet()) {
            String term = entry.getKey();
            double weight = 1.0 + Math.log(entry.getValue());
            int index = Math.floorMod(term.hashCode(), dimension);
            int sign = (term.hashCode() * 31) % 2 == 0 ? 1 : -1;
            vector[index] += (float) (sign * weight);
        }
        normalize(vector);
        return Embedding.from(vector);
    }

    /** 提取中文单字、二元组以及英文/数字单词。 */
    private Map<String, Integer> tokenize(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        Map<String, Integer> terms = new HashMap<>();
        StringBuilder word = new StringBuilder();
        List<Character> cjk = new ArrayList<>();
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (isCjk(c)) {
                flushWord(terms, word);
                cjk.add(c);
            } else if (Character.isLetterOrDigit(c)) {
                word.append(c);
            } else {
                flushWord(terms, word);
            }
        }
        flushWord(terms, word);
        for (char c : cjk) {
            addTerm(terms, "u:" + c, 1);
        }
        for (int i = 0; i + 1 < cjk.size(); i++) {
            addTerm(terms, "b:" + cjk.get(i) + cjk.get(i + 1), 1);
        }
        return terms;
    }

    private boolean isCjk(char c) {
        return c >= 0x4E00 && c <= 0x9FFF;
    }

    private void flushWord(Map<String, Integer> terms, StringBuilder word) {
        if (word.length() > 0) {
            addTerm(terms, "w:" + word, 2);
            word.setLength(0);
        }
    }

    private void addTerm(Map<String, Integer> terms, String term, int weight) {
        terms.merge(term, weight, Integer::sum);
    }

    private void normalize(float[] vector) {
        double sum = 0;
        for (float v : vector) {
            sum += v * v;
        }
        if (sum == 0) {
            return;
        }
        float norm = (float) Math.sqrt(sum);
        for (int i = 0; i < vector.length; i++) {
            vector[i] = vector[i] / norm;
        }
    }
}
