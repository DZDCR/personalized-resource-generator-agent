package com.example.learning.service;

import com.example.learning.common.JsonUtils;
import com.example.learning.entity.LearningPathEntity;
import com.example.learning.entity.PathNodeEntity;
import com.example.learning.entity.ResourceEntity;
import com.example.learning.repository.LearningPathRepository;
import com.example.learning.repository.PathNodeRepository;
import com.example.learning.repository.ResourceRepository;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 学习路径服务：知识图谱先修闭包 + 拓扑顺序 → 持久化到 learning_paths / path_nodes，
 * 节点关联真实资源 id；评估后按薄弱知识点插入节点、对已掌握节点跳过。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PathService {

    private final KnowledgeGraphService knowledgeGraphService;
    private final LearningPathRepository pathRepository;
    private final PathNodeRepository nodeRepository;
    private final ResourceRepository resourceRepository;
    private final JsonUtils jsonUtils;

    /** 生成学习路径并落库（每次生成都是新版本，旧版本保留）。 */
    @Transactional
    public Map<String, Object> generate(Long studentId, String targetTopic) {
        List<String> closure = knowledgeGraphService.prerequisiteClosure(targetTopic);
        List<String> ordered = new ArrayList<>(knowledgeGraphService.topologicalSort(closure));
        if (ordered.stream().noneMatch(topic -> topic.equals(targetTopic))) {
            ordered.add(targetTopic);
        }

        LearningPathEntity path = new LearningPathEntity();
        path.setStudentId(studentId);
        path.setTargetTopic(targetTopic);
        path.setStatus("IN_PROGRESS");
        path.setPlanVersion(latestVersion(studentId) + 1);
        path.setCreatedAt(Instant.now());
        path.setUpdatedAt(Instant.now());
        path.setPlanJson("[]");
        pathRepository.save(path);

        List<Map<String, Object>> steps = new ArrayList<>();
        int order = 0;
        for (String topic : ordered) {
            List<Long> resourceIds = resourceIdsFor(studentId, topic);
            PathNodeEntity node = new PathNodeEntity();
            node.setPathId(path.getId());
            node.setOrderIndex(order);
            node.setTopic(topic);
            node.setResourceIds(jsonUtils.write(resourceIds));
            node.setStatus(order == 0 ? PathNodeEntity.NodeStatus.AVAILABLE : PathNodeEntity.NodeStatus.LOCKED);
            nodeRepository.save(node);

            Map<String, Object> step = new LinkedHashMap<>();
            step.put("id", node.getId());
            step.put("orderIndex", order);
            step.put("topic", topic);
            step.put("status", node.getStatus().name());
            step.put("resourceIds", resourceIds);
            steps.add(step);
            order++;
        }
        path.setPlanJson(jsonUtils.write(steps));
        pathRepository.save(path);

        Map<String, Integer> estimate = estimate(ordered);
        Map<String, Object> plan = new LinkedHashMap<>();
        plan.put("studentId", studentId);
        plan.put("target", targetTopic);
        plan.put("pathId", path.getId());
        plan.put("planVersion", path.getPlanVersion());
        plan.put("stepOrder", steps);
        plan.put("estimatedMinutes", estimate);
        plan.put("checkpointPassRate", 0.8);
        log.info("学习路径已落库 student={} path={} target={} 节点数={}", studentId, path.getId(), targetTopic, steps.size());
        return plan;
    }

    /** 当前进行中的路径（含节点）。 */
    public Map<String, Object> current(Long studentId) {
        LearningPathEntity path = currentPath(studentId);
        if (path == null) {
            return Map.of("studentId", studentId, "steps", List.of());
        }
        List<PathNodeEntity> nodes = nodeRepository.findByPathIdOrderByOrderIndexAsc(path.getId());
        List<Map<String, Object>> steps = nodes.stream().map(this::toStep).toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("studentId", studentId);
        result.put("pathId", path.getId());
        result.put("target", path.getTargetTopic());
        result.put("planVersion", path.getPlanVersion());
        result.put("status", path.getStatus());
        result.put("steps", steps);
        result.put("estimatedMinutes", estimate(nodes.stream().map(PathNodeEntity::getTopic).toList()));
        return result;
    }

    /** 节点完成：标记 DONE 并解锁下一个节点。 */
    @Transactional
    public Map<String, Object> completeNode(Long studentId, Long nodeId) {
        PathNodeEntity node = nodeRepository.findById(nodeId)
                .orElseThrow(() -> new com.example.learning.common.BizException(404, "路径节点不存在"));
        LearningPathEntity path = pathRepository.findById(node.getPathId())
                .orElseThrow(() -> new com.example.learning.common.BizException(404, "学习路径不存在"));
        if (!path.getStudentId().equals(studentId)) {
            throw new com.example.learning.common.BizException(403, "该路径不属于当前学生");
        }
        node.setStatus(PathNodeEntity.NodeStatus.DONE);
        node.setFinishedAt(Instant.now());
        nodeRepository.save(node);

        nodeRepository.findByPathIdOrderByOrderIndexAsc(path.getId()).stream()
                .filter(next -> next.getStatus() == PathNodeEntity.NodeStatus.LOCKED)
                .min(Comparator.comparing(PathNodeEntity::getOrderIndex))
                .ifPresent(next -> {
                    next.setStatus(PathNodeEntity.NodeStatus.AVAILABLE);
                    nodeRepository.save(next);
                });

        path.setUpdatedAt(Instant.now());
        path.setPlanVersion(path.getPlanVersion() == null ? 2 : path.getPlanVersion() + 1);
        pathRepository.save(path);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("nodeId", node.getId());
        result.put("status", node.getStatus().name());
        result.put("pathId", path.getId());
        log.info("路径节点完成 student={} node={} topic={}", studentId, nodeId, node.getTopic());
        return result;
    }

    /**
     * 评估后调整路径：
     * <ul>
     *   <li>薄弱知识点（得分 &lt; 60）若路径中没有，追加一个节点；</li>
     *   <li>知识掌握很高（≥85）时，把非薄弱节点标记为 DONE，避免重复学习。</li>
     * </ul>
     */
    @Transactional
    public void adjustAfterAssessment(Long studentId, Map<String, Object> assessment) {
        LearningPathEntity path = currentPath(studentId);
        if (path == null) {
            log.info("评估后无进行中路径，跳过动态调整 student={}", studentId);
            return;
        }
        List<PathNodeEntity> nodes = new ArrayList<>(nodeRepository.findByPathIdOrderByOrderIndexAsc(path.getId()));
        List<String> weakPoints = stringList(assessment.get("weakPoints"));
        double scoreTotal = number(assessment.get("scoreTotal"));

        int changed = 0;
        if (scoreTotal >= 85) {
            for (PathNodeEntity node : nodes) {
                if (node.getStatus() != PathNodeEntity.NodeStatus.DONE && !containsAny(node.getTopic(), weakPoints)) {
                    node.setStatus(PathNodeEntity.NodeStatus.DONE);
                    node.setFinishedAt(Instant.now());
                    nodeRepository.save(node);
                    changed++;
                }
            }
        }

        int nextOrder = nodes.stream().map(PathNodeEntity::getOrderIndex).filter(java.util.Objects::nonNull)
                .max(Integer::compareTo).orElse(-1) + 1;
        for (String point : weakPoints) {
            boolean exists = nodes.stream().anyMatch(node -> node.getTopic() != null
                    && (node.getTopic().contains(point) || point.contains(node.getTopic())));
            if (exists) {
                continue;
            }
            PathNodeEntity node = new PathNodeEntity();
            node.setPathId(path.getId());
            node.setOrderIndex(nextOrder++);
            node.setTopic(point);
            node.setResourceIds(jsonUtils.write(resourceIdsFor(studentId, point)));
            node.setStatus(PathNodeEntity.NodeStatus.AVAILABLE);
            nodeRepository.save(node);
            nodes.add(node);
            changed++;
        }

        if (changed > 0) {
            path.setPlanJson(jsonUtils.write(nodes.stream().map(this::toStep).toList()));
            path.setPlanVersion(path.getPlanVersion() == null ? 2 : path.getPlanVersion() + 1);
            path.setUpdatedAt(Instant.now());
            pathRepository.save(path);
        }
        log.info("评估后路径调整 student={} path={} 薄弱点={} 变更节点={}",
                studentId, path.getId(), weakPoints, changed);
    }

    private LearningPathEntity currentPath(Long studentId) {
        return pathRepository.findTopByStudentIdAndStatusOrderByUpdatedAtDesc(studentId, "IN_PROGRESS")
                .orElseGet(() -> pathRepository.findAll().stream()
                        .filter(p -> p.getStudentId().equals(studentId))
                        .max(Comparator.comparing(LearningPathEntity::getUpdatedAt,
                                Comparator.nullsFirst(Comparator.naturalOrder())))
                        .orElse(null));
    }

    private int latestVersion(Long studentId) {
        return pathRepository.findAll().stream()
                .filter(p -> p.getStudentId().equals(studentId))
                .map(LearningPathEntity::getPlanVersion)
                .filter(java.util.Objects::nonNull)
                .max(Integer::compareTo)
                .orElse(0);
    }

    /** 按主题匹配已发布资源：主题包含关系或知识点命中，最多取 3 个最新资源。 */
    private List<Long> resourceIdsFor(Long studentId, String topic) {
        String key = normalize(topic);
        return resourceRepository.findAll().stream()
                .filter(r -> r.getStudentId() == null || r.getStudentId().equals(studentId))
                .filter(r -> r.getStatus() == null || "PUBLISHED".equalsIgnoreCase(r.getStatus()))
                .filter(r -> matches(r, key))
                .sorted(Comparator.comparing(ResourceEntity::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(3)
                .map(ResourceEntity::getId)
                .toList();
    }

    private boolean matches(ResourceEntity resource, String key) {
        if (key.isEmpty()) {
            return false;
        }
        String topic = normalize(resource.getTopic());
        if (!topic.isEmpty() && (topic.contains(key) || key.contains(topic))) {
            return true;
        }
        String meta = resource.getMetaJson();
        if (meta == null || meta.isBlank()) {
            return false;
        }
        try {
            JsonNode node = jsonUtils.read(meta, JsonNode.class);
            JsonNode list = node.isArray() ? node : node.path("knowledgePoints");
            if (list.isArray()) {
                for (JsonNode item : list) {
                    String point = normalize(item.asText());
                    if (!point.isEmpty() && (point.contains(key) || key.contains(point))) {
                        return true;
                    }
                }
            }
        } catch (Exception e) {
            log.debug("资源 meta 解析失败 resource={}: {}", resource.getId(), e.getMessage());
        }
        return false;
    }

    private Map<String, Object> toStep(PathNodeEntity node) {
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("id", node.getId());
        step.put("orderIndex", node.getOrderIndex());
        step.put("topic", node.getTopic());
        step.put("status", node.getStatus() == null ? "LOCKED" : node.getStatus().name());
        step.put("resourceIds", parseIds(node.getResourceIds()));
        return step;
    }

    private List<Long> parseIds(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            JsonNode node = jsonUtils.read(json, JsonNode.class);
            List<Long> ids = new ArrayList<>();
            if (node.isArray()) {
                node.forEach(item -> ids.add(item.asLong()));
            }
            return ids;
        } catch (Exception e) {
            return List.of();
        }
    }

    private boolean containsAny(String topic, List<String> points) {
        if (topic == null) {
            return false;
        }
        String normalized = normalize(topic);
        return points.stream().map(this::normalize)
                .anyMatch(point -> !point.isEmpty() && (normalized.contains(point) || point.contains(normalized)));
    }

    @SuppressWarnings("unchecked")
    private List<String> stringList(Object value) {
        if (value instanceof List<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        return List.of();
    }

    private double number(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        try {
            return value == null ? 0 : Double.parseDouble(String.valueOf(value));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
    }

    private Map<String, Integer> estimate(List<String> topics) {
        Map<String, Integer> estimate = new LinkedHashMap<>();
        for (String topic : topics) {
            estimate.put(topic, 45);
        }
        return estimate;
    }
}
