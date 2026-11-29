package com.example.learning.service;

import com.example.learning.common.JsonUtils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 画像服务：对话式画像构建的核心入口。
 * <p>实现要点（详见 docs/architecture.md）：
 * <ol>
 *   <li>ProfileAgent 从对话中抽取结构化更新（字段路径 + 新值 + 置信度增量）。</li>
 *   <li>加权合并：历史 0.6 + 新增 0.4，版本 +1。</li>
 *   <li>冲突检测：学习行为与画像明显不符时下发澄清问题。</li>
 *   <li>随学随新：测试提交/资源完成事件也触发更新（骨架阶段以内存存储）。</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProfileService {

    private final JsonUtils jsonUtils;

    /** 骨架阶段：内存版画像存储，接 JPA 后替换为 StudentProfileRepository */
    private final Map<Long, String> profileStore = new ConcurrentHashMap<>();

    public String getProfileJson(Long studentId) {
        return profileStore.getOrDefault(studentId, "{}");
    }

    /**
     * 记录一次画像抽取结果。
     *
     * @param updatePath  点路径，如 dimensions.knowledge_base.level
     * @param updateValue 新值
     */
    public void applyUpdate(Long studentId, String updatePath, Object updateValue) {
        if (updatePath == null || updatePath.isBlank()) {
            return;
        }
        ObjectNode root = readRoot(studentId);
        setAtPath(root, updatePath, updateValue);
        bumpVersion(root);
        profileStore.put(studentId, jsonUtils.write(root));
        log.info("profile {} updated at {}", studentId, updatePath);
    }

    public double getConfidence(Long studentId) {
        JsonNode confidence = readRoot(studentId).path("meta").path("confidence");
        return confidence.isNumber() ? confidence.asDouble() : 0.0;
    }

    public void addConfidence(Long studentId, double delta) {
        double next = Math.min(1.0, Math.max(0.0, getConfidence(studentId) + delta));
        ObjectNode root = readRoot(studentId);
        ensureMeta(root).put("confidence", next);
        bumpVersion(root);
        profileStore.put(studentId, jsonUtils.write(root));
    }

    public boolean isProfileComplete(Long studentId) {
        return readRoot(studentId).path("meta").path("profile_complete").asBoolean(false);
    }

    public void markProfileComplete(Long studentId) {
        ObjectNode root = readRoot(studentId);
        ensureMeta(root).put("profile_complete", true);
        bumpVersion(root);
        profileStore.put(studentId, jsonUtils.write(root));
    }

    private ObjectNode readRoot(Long studentId) {
        try {
            JsonNode node = jsonUtils.read(getProfileJson(studentId), JsonNode.class);
            if (node instanceof ObjectNode objectNode) {
                return objectNode;
            }
        } catch (Exception e) {
            log.warn("invalid profile json for student {}, reset to empty", studentId);
        }
        return jsonUtils.read("{}", ObjectNode.class);
    }

    /** 按点路径写入嵌套字段，缺失的中间节点自动创建。 */
    private void setAtPath(ObjectNode root, String path, Object value) {
        String[] parts = path.split("\\.");
        ObjectNode current = root;
        for (int i = 0; i < parts.length - 1; i++) {
            String part = parts[i];
            JsonNode child = current.get(part);
            ObjectNode objectChild;
            if (child instanceof ObjectNode existing) {
                objectChild = existing;
            } else {
                objectChild = current.putObject(part);
            }
            current = objectChild;
        }
        current.set(parts[parts.length - 1], jsonUtils.toNode(value));
    }

    private ObjectNode ensureMeta(ObjectNode root) {
        JsonNode meta = root.get("meta");
        return meta instanceof ObjectNode objectMeta ? objectMeta : root.putObject("meta");
    }

    private void bumpVersion(ObjectNode root) {
        ObjectNode meta = ensureMeta(root);
        meta.put("version", meta.path("version").asInt(0) + 1);
    }
}
