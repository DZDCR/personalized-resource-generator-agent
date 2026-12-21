package com.example.learning.path.service;

import com.example.learning.common.JsonUtils;
import com.example.learning.path.entity.LearningPathEntity;
import com.example.learning.path.entity.PathNodeEntity;
import com.example.learning.resource.entity.ResourceEntity;
import com.example.learning.path.repository.LearningPathRepository;
import com.example.learning.path.repository.PathNodeRepository;
import com.example.learning.resource.repository.ResourceRepository;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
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
            // 每个主题按资源类型各取最新一条（含学生自己生成、尚未发布的资源），
            // 这样路径节点可以直接链接到六类产物，视频脚本也会出现在链接里。
            List<ResourceEntity> resources = matchingResources(studentId, topic);
            List<Long> resourceIds = resources.stream().map(ResourceEntity::getId).toList();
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
            step.put("resources", resourceLinks(resources));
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
        List<Map<String, Object>> steps = nodes.stream()
                .map(node -> toStep(node, path.getStudentId()))
                .toList();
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
            path.setPlanJson(jsonUtils.write(nodes.stream()
                    .map(node -> toStep(node, studentId))
                    .toList()));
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

    /** 节点关联资源 id：每个资源类型各取最新一条，包含本人生成的草稿。 */
    private List<Long> resourceIdsFor(Long studentId, String topic) {
        return matchingResources(studentId, topic).stream().map(ResourceEntity::getId).toList();
    }

    /**
     * 按主题/知识点匹配资源，每个类型只保留最新的一条。
     *
     * <p>已发布资源对所有人可见；学生自己的 DRAFT / IN_REVIEW / APPROVED 资源也可以
     * 直接出现在自己的路径里（别人未发布的资源仍不可见），这样刚生成的视频脚本
     * 等内容不用先走审核就能从路径节点打开。视频脚本类型排在最前，便于直接看到。
     */
    private List<ResourceEntity> matchingResources(Long studentId, String topic) {
        String key = normalize(topic);
        if (key.isEmpty()) {
            return List.of();
        }
        Map<ResourceEntity.ResourceType, ResourceEntity> latestByType =
                new EnumMap<>(ResourceEntity.ResourceType.class);
        resourceRepository.findAll().stream()
                .filter(r -> accessibleTo(r, studentId))
                .filter(r -> matches(r, key))
                .sorted(Comparator
                        .comparing(ResourceEntity::getCreatedAt,
                                Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(ResourceEntity::getId,
                                Comparator.nullsLast(Comparator.reverseOrder())))
                .forEach(r -> {
                    if (r.getType() != null) {
                        latestByType.putIfAbsent(r.getType(), r);
                    }
                });
        return latestByType.values().stream()
                .sorted(Comparator.comparingInt(r -> typePriority(r.getType())))
                .toList();
    }

    private boolean accessibleTo(ResourceEntity resource, Long studentId) {
        boolean own = resource.getStudentId() != null && resource.getStudentId().equals(studentId);
        if (resource.getStudentId() != null && !own) {
            return false;
        }
        String status = resource.getStatus();
        boolean published = status == null || "PUBLISHED".equalsIgnoreCase(status);
        boolean ownUsable = own && (status == null || !"REJECTED".equalsIgnoreCase(status));
        return published || ownUsable;
    }

    private List<Map<String, Object>> resourceLinks(List<ResourceEntity> resources) {
        return resources.stream().map(resource -> {
            Map<String, Object> link = new LinkedHashMap<>();
            link.put("id", resource.getId());
            link.put("type", resource.getType() == null ? null : resource.getType().name());
            link.put("topic", resource.getTopic());
            link.put("difficulty", resource.getDifficulty());
            link.put("status", resource.getStatus());
            return link;
        }).toList();
    }

    /** 视频脚本优先，其次文档、导图、题库、阅读、代码。 */
    private int typePriority(ResourceEntity.ResourceType type) {
        if (type == null) {
            return 99;
        }
        return switch (type) {
            case VIDEO_SCRIPT -> 0;
            case DOC -> 1;
            case MINDMAP -> 2;
            case QUIZ -> 3;
            case READING -> 4;
            case CODE -> 5;
        };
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

    private Map<String, Object> toStep(PathNodeEntity node, Long studentId) {
        // 每次读取都按当前资源库重新匹配，路径创建后新生成的资源也能立即出现在节点下。
        List<ResourceEntity> resources = matchingResources(studentId, node.getTopic());
        if (resources.isEmpty()) {
            // 兼容旧数据：新规则匹配不到时退回节点里存的资源 id。
            List<Long> storedIds = parseIds(node.getResourceIds());
            if (!storedIds.isEmpty()) {
                resources = resourceRepository.findAllById(storedIds).stream()
                        .filter(resource -> accessibleTo(resource, studentId))
                        .sorted(Comparator.comparingInt(resource -> typePriority(resource.getType())))
                        .toList();
            }
        }
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("id", node.getId());
        step.put("orderIndex", node.getOrderIndex());
        step.put("topic", node.getTopic());
        step.put("status", node.getStatus() == null ? "LOCKED" : node.getStatus().name());
        step.put("resourceIds", resources.stream().map(ResourceEntity::getId).toList());
        step.put("resources", resourceLinks(resources));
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
