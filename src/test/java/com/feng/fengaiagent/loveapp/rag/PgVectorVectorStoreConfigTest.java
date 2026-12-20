package com.feng.fengaiagent.loveapp.rag;

import jakarta.annotation.Resource;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

@SpringBootTest
class PgVectorVectorStoreConfigTest {

    @Resource
    private VectorStore pgVectorVectorStore;

    @Resource
    private LoveAppDocumentLoader loveAppDocumentLoader;

    @Resource
    private JdbcTemplate jdbcTemplate;

    /**
     * 一次性知识库入库（手动执行，不在应用启动流程中）：
     * mvn test -Dtest=PgVectorVectorStoreConfigTest#ingestKnowledgeBaseOnce
     * 幂等：vector_store 表非空时跳过，避免重复入库；
     * 文档更新后需重灌时，先手动清空 vector_store 表再执行本方法。
     */
    @Test
    void ingestKnowledgeBaseOnce() {
        Integer count = jdbcTemplate.queryForObject("SELECT count(*) FROM vector_store", Integer.class);
        if (count != null && count > 0) {
            System.out.println("vector_store 已有 " + count + " 条向量，跳过入库（如需重灌请先清空该表）");
            return;
        }
        List<Document> documents = loveAppDocumentLoader.loadMarkdowns();
        Assertions.assertFalse(documents.isEmpty(), "未加载到任何 Markdown 文档");
        pgVectorVectorStore.add(documents);
        Integer after = jdbcTemplate.queryForObject("SELECT count(*) FROM vector_store", Integer.class);
        System.out.println("入库完成：文档片段 " + documents.size() + " 条，表内向量 " + after + " 条");
        Assertions.assertEquals(documents.size(), after);
        // 抽查元数据：status 标签应存在（供 LoveAppRagCustomAdvisorFactory 过滤用）
        Integer withStatus = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM vector_store WHERE metadata->>'status' IS NOT NULL", Integer.class);
        System.out.println("含 status 元数据的向量：" + withStatus + " 条");
        Assertions.assertEquals(after, withStatus);
    }

    @Test
    void pgVectorVectorStore() {
        List<Document> documents = List.of(
                new Document("风风儿？在学编程啊，在做项目啊", Map.of("meta1", "meta1")),
                new Document("项目教程 www.baidu.com"),
                new Document("风风这小伙子比较帅气", Map.of("meta2", "meta2")));
        // 添加文档
        pgVectorVectorStore.add(documents);
        // 相似度查询
        List<Document> results = pgVectorVectorStore.similaritySearch(SearchRequest.builder().query("怎么学编程啊").topK(3).build());
        Assertions.assertNotNull(results);
    }
}
