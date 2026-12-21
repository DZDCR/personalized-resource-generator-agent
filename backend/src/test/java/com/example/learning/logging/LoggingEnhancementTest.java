package com.example.learning.logging;

import com.example.learning.common.BizException;
import com.example.learning.controller.LogTestController;
import com.example.learning.auth.entity.DataChangeLog;
import com.example.learning.resource.entity.ResourceEntity;
import com.example.learning.logging.entity.SysOperationLog;
import com.example.learning.logging.aop.OperationLogAspect;
import com.example.learning.auth.repository.DataChangeLogRepository;
import com.example.learning.resource.repository.ResourceRepository;
import com.example.learning.logging.repository.SysOperationLogRepository;
import com.example.learning.auth.service.DataChangeLogService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 日志增强能力集成测试：AOP 操作日志落库、数据变更日志与按日志恢复。
 */
@SpringBootTest(
        classes = LoggingEnhancementTest.TestApplication.class,
        properties = "spring.main.web-application-type=none")
@ActiveProfiles("test")
class LoggingEnhancementTest {

    @SpringBootApplication(
            scanBasePackages = "com.example.learning.nonexistent",
            excludeName = {
                    "org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration",
                    "org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration",
                    "org.springframework.boot.autoconfigure.neo4j.Neo4jAutoConfiguration",
                    "org.springframework.boot.autoconfigure.data.neo4j.Neo4jDataAutoConfiguration",
                    "org.springframework.boot.autoconfigure.data.neo4j.Neo4jRepositoriesAutoConfiguration",
                    "org.springframework.boot.autoconfigure.amqp.RabbitAutoConfiguration"
            })
    @EntityScan(basePackageClasses = {ResourceEntity.class, DataChangeLog.class})
    @EnableJpaRepositories(basePackageClasses = DataChangeLogRepository.class)
    @Import({DataChangeLogService.class, OperationLogAspect.class, LogTestController.class})
    static class TestApplication {
        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper().findAndRegisterModules();
        }
    }

    @Autowired
    private DataChangeLogService dataChangeLogService;
    @Autowired
    private DataChangeLogRepository dataChangeLogRepository;
    @Autowired
    private ResourceRepository resourceRepository;
    @Autowired
    private SysOperationLogRepository operationLogRepository;
    @Autowired
    private LogTestController logTestController;
    @Autowired
    private EntityManager entityManager;

    @Test
    void aspectRecordsOperationLogAndMasksPassword() {
        logTestController.write(Map.of("name", "alice", "password", "secret123"));

        List<SysOperationLog> logs = operationLogRepository.findAll();
        SysOperationLog entry = logs.stream()
                .filter(l -> "测试动作".equals(l.getAction()))
                .findFirst().orElseThrow();
        assertThat(entry.getModule()).isEqualTo("测试模块");
        assertThat(entry.isSuccess()).isTrue();
        assertThat(entry.getCostMs()).isNotNull();
        assertThat(entry.getRequestParams()).contains("alice").doesNotContain("secret123");
        assertThat(entry.getRequestParams()).contains("***");
    }

    @Test
    void aspectRecordsFailedOperationWithExceptionType() {
        assertThrows(IllegalStateException.class, () -> logTestController.fail());

        SysOperationLog entry = operationLogRepository.findAll().stream()
                .filter(l -> l.getExceptionType() != null && l.getExceptionType().contains("IllegalStateException"))
                .findFirst().orElseThrow();
        assertThat(entry.isSuccess()).isFalse();
        assertThat(entry.getErrorMessage()).contains("boom");
    }

    @Test
    void dataChangeLogCanRestorePreviousValue() {
        ResourceEntity resource = new ResourceEntity();
        resource.setType(ResourceEntity.ResourceType.DOC);
        resource.setTopic("二叉树遍历");
        resource.setStatus("APPROVED");
        resource.setVersion(2);
        resource.setCreatedAt(Instant.now());
        resource = resourceRepository.saveAndFlush(resource);

        dataChangeLogService.recordUpdate("resources", resource.getId(),
                Map.of("status", "DRAFT", "version", 1),
                Map.of("status", "APPROVED", "version", 2),
                "资源审核通过");

        DataChangeLog entry = dataChangeLogRepository.findAll().stream()
                .filter(l -> "resources".equals(l.getTableName()))
                .findFirst().orElseThrow();
        assertThat(entry.isRestored()).isFalse();

        DataChangeLogService.RestoreResult result = dataChangeLogService.restore(entry.getId(), "tester");
        assertThat(result.restored()).isTrue();
        assertThat(result.restoredFields()).containsEntry("status", "DRAFT");

        entityManager.clear();
        ResourceEntity restored = resourceRepository.findById(resource.getId()).orElseThrow();
        assertThat(restored.getStatus()).isEqualTo("DRAFT");
        assertThat(restored.getVersion()).isEqualTo(1);

        DataChangeLog reloaded = dataChangeLogRepository.findById(entry.getId()).orElseThrow();
        assertThat(reloaded.isRestored()).isTrue();
        assertThat(reloaded.getRestoredBy()).isEqualTo("tester");

        // 同一条日志不允许重复恢复
        assertThrows(BizException.class, () -> dataChangeLogService.restore(entry.getId(), "tester"));
    }
}