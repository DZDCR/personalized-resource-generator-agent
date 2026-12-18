package com.example.learning.service;

import com.example.learning.agent.product.*;
import com.example.learning.common.BizException;
import com.example.learning.dto.response.ResourceSummary;
import com.example.learning.entity.ResourceEntity;
import com.example.learning.repository.ResourceRepository;
import com.example.learning.common.JsonUtils;
import com.example.learning.search.ResourceSearchService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 资源服务：多智能体产物持久化、向量入库（骨架阶段留空）、查询。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ResourceService {

    private final ResourceRepository resourceRepository;
    private final ProfileService profileService;
    private final JsonUtils jsonUtils;
    private final ResourceSearchService resourceSearchService;
    private final DataChangeLogService dataChangeLogService;

    /** 将六类产物写入资源表，并留出向量入库钩子。 */
    @Transactional
    public void save(ResourceBundle bundle, ResourceBlueprint spec, Long studentId, String taskId) {
        int saved = 0;
        if (saveOne(taskId, studentId, spec, ResourceEntity.ResourceType.DOC, bundle.doc())) saved++;
        if (saveOne(taskId, studentId, spec, ResourceEntity.ResourceType.MINDMAP, bundle.mindmap())) saved++;
        if (saveOne(taskId, studentId, spec, ResourceEntity.ResourceType.QUIZ, bundle.quiz())) saved++;
        if (saveOne(taskId, studentId, spec, ResourceEntity.ResourceType.READING, bundle.reading())) saved++;
        if (saveOne(taskId, studentId, spec, ResourceEntity.ResourceType.VIDEO_SCRIPT, bundle.video())) saved++;
        if (saveOne(taskId, studentId, spec, ResourceEntity.ResourceType.CODE, bundle.code())) saved++;
        // 汇总一条：taskId 能把这次生成的所有日志（各 Agent + 入库）串起来
        log.info("资源入库完成 taskId={} studentId={} topic={} 成功={}/6",
                taskId, studentId, spec.topic(), saved);
        // TODO: encodeToVector(bundle, spec)  // Qdrant 语义入库
    }

    private boolean saveOne(String taskId, Long studentId, ResourceBlueprint spec,
                            ResourceEntity.ResourceType type, Object product) {
        if (product == null) {
            log.warn("task {} missing resource type {}", taskId, type);
            return false;
        }
        List<String> errors = validate(type, product);
        ResourceEntity entity = new ResourceEntity();
        entity.setTaskId(taskId);
        entity.setStudentId(studentId);
        entity.setType(type);
        entity.setTopic(spec.topic());
        entity.setDifficulty(spec.difficulty());
        entity.setContentJson(jsonUtils.write(product));
        entity.setMetaJson(metaJson(spec.knowledgePoints(), errors));
        // 生成结果先落 DRAFT，审核通过并发布后才进入推荐池；结构非法直接 REJECTED。
        entity.setStatus(errors.isEmpty() ? "DRAFT" : "REJECTED");
        entity.setVersion(1);
        if (entity.getCreatedAt() == null) {
            entity.setCreatedAt(Instant.now());
        }
        ResourceEntity saved = resourceRepository.save(entity);
        // 业务双写：事务提交后再更新倒排索引，回滚不会留下脏索引
        resourceSearchService.indexAfterCommit(saved);
        if (!errors.isEmpty()) {
            log.warn("资源结构校验未通过 task={} type={} 错误={}", taskId, type, errors);
        }
        return true;
    }

    /** 生成后的结构校验：题库选项与答案一致、导图 JSON 合法、代码非空。 */
    private List<String> validate(ResourceEntity.ResourceType type, Object product) {
        List<String> errors = new java.util.ArrayList<>();
        switch (type) {
            case QUIZ -> {
                if (!(product instanceof com.example.learning.agent.product.QuizSet quiz)
                        || quiz.items() == null || quiz.items().isEmpty()) {
                    errors.add("题库为空");
                    break;
                }
                for (int i = 0; i < quiz.items().size(); i++) {
                    var item = quiz.items().get(i);
                    if (item.question() == null || item.question().isBlank()) {
                        errors.add("第 " + (i + 1) + " 题缺少题干");
                    }
                    if (item.options() == null || item.options().size() < 2) {
                        errors.add("第 " + (i + 1) + " 题选项不足");
                    } else if (!answerConsistent(item.answer(), item.options())) {
                        errors.add("第 " + (i + 1) + " 题答案与选项不一致");
                    }
                }
            }
            case MINDMAP -> {
                if (!(product instanceof com.example.learning.agent.product.MindmapData mindmap)
                        || mindmap.jsonTree() == null || mindmap.jsonTree().isBlank()) {
                    errors.add("思维导图 JSON 为空");
                    break;
                }
                try {
                    jsonUtils.read(mindmap.jsonTree(), com.fasterxml.jackson.databind.JsonNode.class);
                } catch (Exception e) {
                    errors.add("思维导图 JSON 非法：" + e.getMessage());
                }
            }
            case CODE -> {
                if (!(product instanceof com.example.learning.agent.product.CodeCaseSet code)
                        || code.cases() == null || code.cases().isEmpty()) {
                    errors.add("代码案例为空");
                    break;
                }
                for (int i = 0; i < code.cases().size(); i++) {
                    var item = code.cases().get(i);
                    if (item.code() == null || item.code().isBlank()) {
                        errors.add("第 " + (i + 1) + " 个代码案例内容为空");
                    }
                }
            }
            default -> {
            }
        }
        return errors;
    }

    private boolean answerConsistent(String answer, List<String> options) {
        if (answer == null || answer.isBlank()) {
            return false;
        }
        String normalized = answer.trim();
        if (normalized.matches("^[A-Za-z]$")) {
            int index = Character.toUpperCase(normalized.charAt(0)) - 'A';
            return index >= 0 && index < options.size();
        }
        if (normalized.matches("^\\d+$")) {
            int index = Integer.parseInt(normalized) - 1;
            return index >= 0 && index < options.size();
        }
        String plain = normalized.replaceAll("^[A-Da-d][.、:：)]\\s*", "").trim();
        return options.stream().anyMatch(option -> option != null && option.trim().equals(plain));
    }

    private String metaJson(List<String> knowledgePoints, List<String> errors) {
        if (errors.isEmpty()) {
            return jsonUtils.write(knowledgePoints);
        }
        java.util.Map<String, Object> meta = new java.util.LinkedHashMap<>();
        meta.put("knowledgePoints", knowledgePoints);
        meta.put("validationErrors", errors);
        return jsonUtils.write(meta);
    }

    /** 待审核资源：DRAFT / IN_REVIEW / APPROVED。 */
    public List<ResourceEntity> pendingReview() {
        return resourceRepository.findAll().stream()
                .filter(r -> r.getStatus() != null && !"PUBLISHED".equalsIgnoreCase(r.getStatus()))
                .sorted(java.util.Comparator.comparing(ResourceEntity::getCreatedAt,
                        java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder())))
                .toList();
    }

    /** 审核：通过进入 APPROVED，拒绝进入 REJECTED。 */
    @Transactional
    public ResourceEntity review(Long id, boolean approved, String comment, String actor) {
        ResourceEntity entity = get(id);
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("status", entity.getStatus());
        before.put("version", entity.getVersion());
        entity.setStatus(approved ? "APPROVED" : "REJECTED");
        entity.setVersion(entity.getVersion() == null ? 2 : entity.getVersion() + 1);
        resourceRepository.save(entity);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", entity.getStatus());
        after.put("version", entity.getVersion());
        dataChangeLogService.recordUpdate("resources", id, before, after,
                "资源审核 " + (approved ? "通过" : "拒绝") + " 审核人=" + actor);
        log.info("资源审核 id={} 结果={} 审核人={} 意见={}", id, entity.getStatus(), actor, comment);
        return entity;
    }

    /** 发布：APPROVED（或 DRAFT）→ PUBLISHED，之后进入推荐池。 */
    @Transactional
    public ResourceEntity publish(Long id, String actor) {
        ResourceEntity entity = get(id);
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("status", entity.getStatus());
        before.put("version", entity.getVersion());
        entity.setStatus("PUBLISHED");
        entity.setVersion(entity.getVersion() == null ? 2 : entity.getVersion() + 1);
        resourceRepository.save(entity);
        resourceSearchService.indexAfterCommit(entity);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", entity.getStatus());
        after.put("version", entity.getVersion());
        dataChangeLogService.recordUpdate("resources", id, before, after, "资源发布 发布人=" + actor);
        log.info("资源发布 id={} 发布人={}", id, actor);
        return entity;
    }

    public List<ResourceSummary> listByStudent(Long studentId) {
        List<ResourceEntity> all = resourceRepository.findAll();
        return all.stream()
                .filter(r -> r.getStudentId() == null || r.getStudentId().equals(studentId))
                .map(r -> new ResourceSummary(r.getId(), r.getType(), r.getTopic(),
                        r.getDifficulty(), r.getMetaJson(), r.getCreatedAt()))
                .toList();
    }

    public ResourceEntity get(Long id) {
        return resourceRepository.findById(id)
                .orElseThrow(() -> new BizException(404, "资源不存在"));
    }

    /** 读取学生最近一版画像 JSON（用于 Agent 上下文），无则返回空对象。 */
    public String loadProfileJson(Long studentId) {
        return profileService.getProfileJson(studentId);
    }
}