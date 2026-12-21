package com.example.learning.auth.service;

import com.example.learning.auth.entity.AuthUser;
import com.example.learning.common.BizException;
import com.example.learning.auth.entity.DataChangeLog;
import com.example.learning.resource.entity.ResourceEntity;
import com.example.learning.auth.repository.DataChangeLogRepository;
import com.example.learning.search.ResourceSearchService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 数据变更日志：写入变更前后的字段值，并支持按日志把记录恢复到变更前。
 *
 * <p>可恢复的表通过 {@link #RESTORABLE_ENTITIES} 白名单登记，
 * 恢复只回写变更日志里记录的字段，当前记录的其他字段保持不变。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DataChangeLogService {

    /**
     * 表名 → JPA 实体白名单。只有登记过的表才允许恢复，避免被任意 SQL 注入。
     */
    private static final Map<String, Class<?>> RESTORABLE_ENTITIES = Map.of(
            "resources", ResourceEntity.class,
            "auth_user", AuthUser.class
    );

    private final DataChangeLogRepository changeLogRepository;
    private final ObjectMapper objectMapper;
    private final EntityManager entityManager;
    /** 可选依赖：日志切片测试不扫描全文检索服务时跳过索引同步。 */
    private final ObjectProvider<ResourceSearchService> resourceSearchServiceProvider;

    // ------------------------------------------------------------------
    // 写入
    // ------------------------------------------------------------------

    /**
     * 记录一次 UPDATE 变更。在业务事务内调用：业务回滚时日志一并回滚，不会留下假记录。
     *
     * @param tableName 表名
     * @param rowId     行主键
     * @param before    变更前被修改字段的值
     * @param after     变更后这些字段的值
     * @param summary   可读摘要
     */
    @Transactional
    public void recordUpdate(String tableName, Object rowId,
                             Map<String, Object> before, Map<String, Object> after,
                             String summary) {
        if (before == null || before.isEmpty()) {
            return;
        }
        try {
            DataChangeLog entry = new DataChangeLog();
            entry.setTraceId(MDC.get("traceId"));
            entry.setTableName(tableName);
            entry.setRowId(String.valueOf(rowId));
            entry.setOperation("UPDATE");
            entry.setBeforeJson(objectMapper.writeValueAsString(before));
            entry.setAfterJson(after == null ? null : objectMapper.writeValueAsString(after));
            entry.setSummary(truncate(summary, 255));
            entry.setOperator(currentUsername());
            entry.setCreatedAt(Instant.now());
            changeLogRepository.save(entry);
            log.info("[数据变更] table={} rowId={} {} -> {} 摘要={}",
                    tableName, rowId, before, after, summary);
        } catch (Exception ex) {
            // 变更日志是旁路能力：序列化/写库失败只记错误日志，不改变业务结果
            log.error("数据变更日志写入失败 table={} rowId={}", tableName, rowId, ex);
        }
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    @Transactional(readOnly = true)
    public PageResult<DataChangeLog> search(String tableName, String rowId, Boolean restored,
                                            int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 200);
        Specification<DataChangeLog> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (tableName != null && !tableName.isBlank()) {
                predicates.add(cb.equal(root.get("tableName"), tableName.trim()));
            }
            if (rowId != null && !rowId.isBlank()) {
                predicates.add(cb.equal(root.get("rowId"), rowId.trim()));
            }
            if (restored != null) {
                predicates.add(cb.equal(root.get("restored"), restored));
            }
            return predicates.isEmpty() ? cb.conjunction() : cb.and(predicates.toArray(Predicate[]::new));
        };
        PageRequest pageable = PageRequest.of(safePage, safeSize,
                Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")));
        Page<DataChangeLog> result = changeLogRepository.findAll(spec, pageable);
        return new PageResult<>(result.getContent(), result.getTotalElements(), safePage, safeSize);
    }

    // ------------------------------------------------------------------
    // 恢复
    // ------------------------------------------------------------------

    /**
     * 按变更日志把记录恢复为变更前的字段值。
     *
     * @param logId    变更日志 id
     * @param operator 执行恢复的操作人
     */
    @Transactional
    public RestoreResult restore(Long logId, String operator) {
        DataChangeLog entry = changeLogRepository.findById(logId)
                .orElseThrow(() -> new BizException(404, "数据变更日志不存在"));
        if (entry.isRestored()) {
            throw new BizException(400, "该变更已经恢复过，不能重复恢复");
        }
        if (!"UPDATE".equals(entry.getOperation())) {
            throw new BizException(400, "当前只支持恢复 UPDATE 类型的变更");
        }
        Class<?> entityClass = RESTORABLE_ENTITIES.get(entry.getTableName());
        if (entityClass == null) {
            throw new BizException(400, "该表未登记为可恢复：" + entry.getTableName());
        }

        Object rowId;
        try {
            rowId = Long.valueOf(entry.getRowId());
        } catch (NumberFormatException ex) {
            throw new BizException(400, "暂不支持非数字主键的恢复：" + entry.getRowId());
        }
        Object current = entityManager.find(entityClass, rowId);
        if (current == null) {
            throw new BizException(409, "当前记录已不存在，无法通过变更日志恢复");
        }

        Map<String, Object> before;
        Map<String, Object> currentValues = new LinkedHashMap<>();
        try {
            before = objectMapper.readValue(entry.getBeforeJson(), new TypeReference<>() {
            });
            // 先读出恢复前的当前值，返回给调用方对比
            @SuppressWarnings("unchecked")
            Map<String, Object> currentMap = objectMapper.convertValue(current, Map.class);
            for (String field : before.keySet()) {
                currentValues.put(field, currentMap.get(field));
            }
            // 只覆盖日志里记录的字段，其他字段保持当前值
            objectMapper.readerForUpdating(current).readValue(entry.getBeforeJson());
        } catch (Exception ex) {
            log.error("解析变更日志失败 id={} table={} rowId={}", logId, entry.getTableName(), entry.getRowId(), ex);
            throw new BizException(500, "变更日志内容无法解析，恢复失败");
        }
        entityManager.flush();

        entry.setRestored(true);
        entry.setRestoredAt(Instant.now());
        entry.setRestoredBy(operator);
        changeLogRepository.save(entry);

        // 资源状态回滚后同步刷新进程内索引与 Elasticsearch，避免检索结果与数据库不一致
        if ("resources".equals(entry.getTableName()) && current instanceof ResourceEntity resource) {
            resourceSearchServiceProvider.ifAvailable(service -> service.indexAfterCommit(resource));
        }

        log.info("[数据恢复] 变更日志 id={} 已将 {}#{} 的字段 {} 从 {} 恢复为 {} 操作人={}",
                logId, entry.getTableName(), entry.getRowId(), before.keySet(), currentValues, before, operator);
        return new RestoreResult(entry.getId(), entry.getTableName(), entry.getRowId(),
                before, currentValues, true);
    }

    private static String currentUsername() {
        String name = null;
        var authentication = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof org.springframework.security.authentication.AnonymousAuthenticationToken)) {
            name = authentication.getName();
        }
        if (name == null || name.isBlank()) {
            name = MDC.get("traceId") == null ? "system" : "anonymous";
        }
        return truncate(name, 64);
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    public record PageResult<T>(List<T> items, long total, int page, int size) {
    }

    /**
     * @param restoredFields 本次恢复回去的字段与值（变更前的值）
     * @param previousValues 恢复之前这些字段的当前值
     */
    public record RestoreResult(Long logId, String tableName, String rowId,
                                Map<String, Object> restoredFields,
                                Map<String, Object> previousValues,
                                boolean restored) {
    }
}