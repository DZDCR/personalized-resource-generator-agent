package com.example.learning.service;

import com.example.learning.agent.product.*;
import com.example.learning.common.BizException;
import com.example.learning.dto.response.ResourceSummary;
import com.example.learning.entity.ResourceEntity;
import com.example.learning.repository.ResourceRepository;
import com.example.learning.repository.StudentProfileRepository;
import com.example.learning.common.JsonUtils;
import com.example.learning.search.ResourceSearchService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * 资源服务：多智能体产物持久化、向量入库（骨架阶段留空）、查询。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ResourceService {

    private final ResourceRepository resourceRepository;
    private final StudentProfileRepository profileRepository;
    private final JsonUtils jsonUtils;
    private final ResourceSearchService resourceSearchService;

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
        ResourceEntity entity = new ResourceEntity();
        entity.setTaskId(taskId);
        entity.setStudentId(studentId);
        entity.setType(type);
        entity.setTopic(spec.topic());
        entity.setDifficulty(spec.difficulty());
        entity.setContentJson(jsonUtils.write(product));
        entity.setMetaJson(jsonUtils.write(spec.knowledgePoints()));
        if (entity.getCreatedAt() == null) {
            entity.setCreatedAt(Instant.now());
        }
        ResourceEntity saved = resourceRepository.save(entity);
        // 业务双写：事务提交后再更新倒排索引，回滚不会留下脏索引
        resourceSearchService.indexAfterCommit(saved);
        return true;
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
        return profileRepository.findTopByStudentIdOrderByVersionDesc(studentId)
                .map(com.example.learning.entity.StudentProfileEntity::getProfileJson)
                .orElse("{}");
    }
}