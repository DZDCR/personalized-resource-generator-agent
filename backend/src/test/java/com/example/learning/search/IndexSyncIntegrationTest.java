package com.example.learning.search;

import com.example.learning.resource.entity.ResourceEntity;
import com.example.learning.resource.repository.ResourceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 索引双写事务语义测试：提交后才写索引、回滚不写、库索引不一致时能对账重建。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("demo")
class IndexSyncIntegrationTest {

    @Autowired
    private ResourceRepository resourceRepository;

    @Autowired
    private ResourceSearchService resourceSearchService;

    @Autowired
    private ResourceIndex resourceIndex;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @BeforeEach
    void setUp() {
        resourceRepository.deleteAll();
        resourceSearchService.rebuild();
    }

    @Test
    @DisplayName("事务提交后才写入倒排索引")
    void indexIsWrittenAfterCommit() {
        transactionTemplate.executeWithoutResult(status -> {
            ResourceEntity saved = resourceRepository.save(newEntity("提交后可见的主题"));
            resourceSearchService.indexAfterCommit(saved);
            // 提交前索引尚未更新，避免读到未提交数据
            assertThat(resourceIndex.size()).isZero();
        });

        assertThat(resourceIndex.size()).isEqualTo(1);
        assertThat(resourceSearchService.search("提交后可见", null, null, "relevance", null, 10, null)
                .total()).isEqualTo(1);
        assertThat(resourceSearchService.pendingReindexCount()).isZero();
    }

    @Test
    @DisplayName("事务回滚不会留下脏索引")
    void rollbackLeavesNoIndex() {
        transactionTemplate.executeWithoutResult(status -> {
            ResourceEntity saved = resourceRepository.save(newEntity("回滚的主题"));
            resourceSearchService.indexAfterCommit(saved);
            status.setRollbackOnly();
        });

        assertThat(resourceRepository.count()).isZero();
        assertThat(resourceIndex.size()).isZero();
        assertThat(resourceSearchService.search("回滚的主题", null, null, "relevance", null, 10, null)
                .total()).isZero();
    }

    @Test
    @DisplayName("对账发现索引缺失时全量重建补齐")
    void reconcileRebuildsMissingDocuments() {
        resourceRepository.save(newEntity("对账主题一"));
        resourceRepository.save(newEntity("对账主题二"));
        assertThat(resourceIndex.size()).isZero();

        resourceSearchService.reconcileIndex();

        assertThat(resourceIndex.size()).isEqualTo(2);
        assertThat(resourceSearchService.search("对账主题", null, null, "relevance", null, 10, null)
                .total()).isEqualTo(2);
    }

    private ResourceEntity newEntity(String topic) {
        ResourceEntity entity = new ResourceEntity();
        entity.setType(ResourceEntity.ResourceType.DOC);
        entity.setTopic(topic);
        entity.setDifficulty("easy");
        entity.setStudentId(1L);
        entity.setContentJson("{\"text\":\"" + topic + "的正文内容\"}");
        entity.setMetaJson("[]");
        entity.setCreatedAt(Instant.now());
        return entity;
    }
}
