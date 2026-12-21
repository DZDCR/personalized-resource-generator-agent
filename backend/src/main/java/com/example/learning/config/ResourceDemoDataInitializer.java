package com.example.learning.config;

import com.example.learning.common.JsonUtils;
import com.example.learning.resource.entity.ResourceEntity;
import com.example.learning.resource.repository.ResourceRepository;
import com.example.learning.search.ResourceSearchService;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 资源检索演示数据：仅在 demo profile 下写入，便于直接体验详情、搜索联想、高亮与筛选。
 * 生产环境保持 app.resource.seed-demo=false（默认关闭）。
 *
 * <p>演示资源是公共内容（student_id 为空），因此所有登录账号都能看到并参与推荐；
 * 已有的旧版“只有一段 text”的演示资源会在启动时原地升级为完整结构化内容。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.resource", name = "seed-demo", havingValue = "true")
public class ResourceDemoDataInitializer implements ApplicationRunner {

    private final ResourceRepository resourceRepository;
    private final ResourceSearchService resourceSearchService;
    private final JsonUtils jsonUtils;

    private record Seed(ResourceEntity.ResourceType type, String topic, String difficulty,
                        Object content, List<String> knowledgePoints) {
    }

    @Override
    public void run(ApplicationArguments args) {
        List<Seed> seeds = seeds();
        if (resourceRepository.count() == 0) {
            Instant base = Instant.now().minusSeconds(60L * 60 * 24 * 7);
            int index = 0;
            for (Seed seed : seeds) {
                ResourceEntity entity = new ResourceEntity();
                applySeed(entity, seed);
                entity.setCreatedAt(base.plusSeconds(3600L * index));
                entity.setStatus("PUBLISHED");
                entity.setVersion(1);
                ResourceEntity saved = resourceRepository.save(entity);
                resourceSearchService.index(saved);
                index++;
            }
            log.info("资源演示数据已写入 {} 条（公共资源）", seeds.size());
            return;
        }

        int upgraded = 0;
        for (ResourceEntity entity : resourceRepository.findAll()) {
            if (!isLegacyTextOnly(entity.getContentJson())) {
                continue;
            }
            if (entity.getStudentId() != null && !entity.getStudentId().equals(1L)) {
                continue;
            }
            Seed seed = seeds.stream()
                    .filter(s -> s.type() == entity.getType() && s.topic().equals(entity.getTopic()))
                    .findFirst()
                    .orElse(null);
            if (seed == null) {
                continue;
            }
            applySeed(entity, seed);
            entity.setStatus("PUBLISHED");
            entity.setVersion(entity.getVersion() == null ? 2 : entity.getVersion() + 1);
            ResourceEntity saved = resourceRepository.save(entity);
            resourceSearchService.index(saved);
            upgraded++;
        }
        if (upgraded > 0) {
            log.info("已升级 {} 条旧版演示资源为结构化内容", upgraded);
        }
    }

    private void applySeed(ResourceEntity entity, Seed seed) {
        entity.setType(seed.type());
        entity.setTopic(seed.topic());
        entity.setDifficulty(seed.difficulty());
        // 演示内容对全部账号公开；学生自己生成的资源仍保持私有。
        entity.setStudentId(null);
        entity.setContentJson(jsonUtils.write(seed.content()));
        entity.setMetaJson(jsonUtils.write(Map.of("knowledgePoints", seed.knowledgePoints())));
    }

    private boolean isLegacyTextOnly(String contentJson) {
        if (contentJson == null || contentJson.isBlank()) {
            return false;
        }
        try {
            JsonNode node = jsonUtils.read(contentJson, JsonNode.class);
            return node != null && node.isObject() && node.has("text") && node.size() == 1;
        } catch (Exception e) {
            return false;
        }
    }

    private List<Seed> seeds() {
        return List.of(
                new Seed(ResourceEntity.ResourceType.DOC, "递归算法", "easy", docRecursion(),
                        List.of("递归算法", "基线条件", "递归条件", "调用栈")),
                new Seed(ResourceEntity.ResourceType.MINDMAP, "递归算法", "easy", mindmapRecursion(),
                        List.of("递归算法", "调用栈", "尾递归")),
                new Seed(ResourceEntity.ResourceType.QUIZ, "动态规划", "medium", quizDynamicProgramming(),
                        List.of("动态规划", "状态转移", "记忆化")),
                new Seed(ResourceEntity.ResourceType.READING, "数据库索引", "medium", readingDatabaseIndex(),
                        List.of("数据库索引", "B+树", "最左前缀", "覆盖索引")),
                new Seed(ResourceEntity.ResourceType.VIDEO_SCRIPT, "HTTP 缓存", "hard", videoHttpCache(),
                        List.of("HTTP缓存", "强缓存", "协商缓存", "ETag")),
                new Seed(ResourceEntity.ResourceType.CODE, "Java 并发编程", "hard", codeJavaConcurrency(),
                        List.of("Java并发", "ReentrantLock", "线程池")),
                new Seed(ResourceEntity.ResourceType.DOC, "红黑树", "hard", docRedBlackTree(),
                        List.of("红黑树", "二叉搜索树", "平衡树")),
                new Seed(ResourceEntity.ResourceType.QUIZ, "手机摄影", "easy", quizMobilePhotography(),
                        List.of("手机摄影", "构图", "三分法"))
        );
    }

    private Object docRecursion() {
        return Map.of(
                "title", "递归算法入门",
                "markdown", """
                        ## 递归算法

                        递归是函数直接或间接调用自身，把一个问题拆成结构相同、规模更小的子问题。

                        ### 两个必要条件
                        1. **基线条件**：何时停止递归。
                        2. **递归条件**：如何把问题缩小并再次调用自身。

                        ### 常见案例
                        - 计算阶乘 n!
                        - 斐波那契数列
                        - 二叉树与图的遍历

                        > 递归深度过大时可能栈溢出；可以用记忆化、迭代或尾递归优化。
                        """,
                "knowledgePoints", List.of("递归算法", "基线条件", "递归条件", "调用栈"));
    }

    private Object mindmapRecursion() {
        Map<String, Object> tree = Map.of(
                "content", "递归算法",
                "children", List.of(
                        Map.of("content", "基线条件", "children", List.of(
                                Map.of("content", "问题可以直接解决"))),
                        Map.of("content", "递归条件", "children", List.of(
                                Map.of("content", "缩小问题规模"),
                                Map.of("content", "调用自身"))),
                        Map.of("content", "调用栈", "children", List.of(
                                Map.of("content", "栈帧保存返回地址"),
                                Map.of("content", "栈溢出风险"))),
                        Map.of("content", "经典应用", "children", List.of(
                                Map.of("content", "阶乘与斐波那契"),
                                Map.of("content", "树与图遍历")))));
        return Map.of("root", "递归算法", "jsonTree", jsonUtils.write(tree));
    }

    private Object quizDynamicProgramming() {
        return Map.of(
                "topic", "动态规划",
                "items", List.of(
                        quizItem("dp-1", "爬楼梯时，到达第 n 级台阶的方法数 dp[n] 通常如何计算？",
                                List.of("dp[n] = dp[n-1] + dp[n-2]", "dp[n] = n", "dp[n] = dp[n-1] * 2",
                                        "dp[n] = dp[n-1] + 1"),
                                "A", "最后一步可以从 n-1 或 n-2 级上来，所以 dp[n] = dp[n-1] + dp[n-2]。", "medium"),
                        quizItem("dp-2", "动态规划相比朴素递归，通常靠什么避免重复计算子问题？",
                                List.of("记忆化或状态表", "深拷贝对象", "使用随机数", "增加线程数"),
                                "A", "把子问题结果保存下来，后续直接复用，避免重复展开递归树。", "medium")));
    }

    private Object readingDatabaseIndex() {
        return Map.of(
                "title", "数据库索引：B+ 树与最左前缀",
                "markdownContent", """
                        ## 数据库索引

                        B+ 树是关系型数据库中最常见的索引结构：所有数据页都在叶子节点，非叶子节点只保存索引键与指针。

                        ### 最左前缀原则
                        联合索引 (a, b, c) 可以支持 a、a+b、a+b+c 的查询条件；如果跳过最左列，索引通常无法生效。

                        ### 覆盖索引
                        当查询需要的列都包含在索引中时，数据库可以直接从索引返回结果，避免回表查询。
                        """,
                "source", "示例拓展阅读");
    }

    private Object videoHttpCache() {
        return Map.of(
                "topic", "HTTP 缓存",
                "segments", List.of(
                        segment(1, "为什么需要 HTTP 缓存", 45, "概念讲解",
                                "浏览器缓存可以减少重复请求、降低延迟，并节省服务器带宽。",
                                "画出浏览器与服务器之间的请求链路。"),
                        segment(2, "强缓存：Cache-Control 与 Expires", 60, "对比讲解",
                                "Cache-Control 通过 max-age 指定缓存秒数；Expires 则是绝对时间。",
                                "用时间轴展示缓存新鲜期。"),
                        segment(3, "协商缓存：ETag 与 Last-Modified", 60, "流程图",
                                "缓存过期后浏览器会携带 If-None-Match 或 If-Modified-Since 询问服务器。",
                                "展示 304 响应如何复用本地副本。")));
    }

    private Object codeJavaConcurrency() {
        String code = """
                import java.util.concurrent.locks.ReentrantLock;

                public class Counter {
                    private final ReentrantLock lock = new ReentrantLock();
                    private int count;

                    public void increment() {
                        lock.lock();
                        try {
                            count++;
                        } finally {
                            lock.unlock();
                        }
                    }

                    public int value() {
                        lock.lock();
                        try {
                            return count;
                        } finally {
                            lock.unlock();
                        }
                    }
                }
                """;
        return Map.of(
                "topic", "Java 并发编程",
                "cases", List.of(
                        codeCase("java", "用 ReentrantLock 保护共享计数器", code,
                                "Counter c = new Counter(); c.increment();",
                                "把 tryLock 与超时结合，判断是否获取到锁，避免长时间阻塞。")));
    }

    private Object docRedBlackTree() {
        return Map.of(
                "title", "红黑树",
                "markdown", """
                        ## 红黑树

                        红黑树是一种自平衡二叉搜索树，通过颜色约束和旋转维持近似平衡。

                        ### 五条性质
                        1. 每个节点是红色或黑色。
                        2. 根节点是黑色。
                        3. 每个叶子节点（NIL）是黑色。
                        4. 红色节点的两个子节点都是黑色。
                        5. 从任一节点到其每个叶子的路径包含相同数目的黑色节点。

                        ### 应用
                        Java 的 TreeMap、TreeSet 以及 Linux 的 CFS 调度器都使用红黑树。
                        """,
                "knowledgePoints", List.of("红黑树", "二叉搜索树", "平衡树"));
    }

    private Object quizMobilePhotography() {
        return Map.of(
                "topic", "手机摄影",
                "items", List.of(
                        quizItem("photo-1", "下面哪种构图方法把画面横竖三等分，并把主体放在交叉点附近？",
                                List.of("三分法", "中心构图", "镜像构图", "留白构图"),
                                "A", "三分法把画面分成九宫格，主体放在交叉点附近更自然。", "easy"),
                        quizItem("photo-2", "想突出画面中的红色手机壳，最直接的做法是？",
                                List.of("利用色彩对比突出主体", "提高画面噪点", "关闭对焦", "降低分辨率"),
                                "A", "鲜明的颜色对比可以让主体从背景中凸显出来。", "easy")));
    }

    private Map<String, Object> quizItem(String id, String question, List<String> options,
                                         String answer, String explanation, String difficulty) {
        return Map.of(
                "id", id,
                "question", question,
                "options", options,
                "answer", answer,
                "explanation", explanation,
                "difficulty", difficulty,
                "type", "single");
    }

    private Map<String, Object> segment(int segmentNo, String title, int durationSec, String sceneType,
                                        String narration, String visualSuggestion) {
        return Map.of(
                "segmentNo", segmentNo,
                "title", title,
                "durationSec", durationSec,
                "sceneType", sceneType,
                "narration", narration,
                "visualSuggestion", visualSuggestion);
    }

    private Map<String, Object> codeCase(String language, String scene, String code,
                                         String runExample, String variation) {
        return Map.of(
                "language", language,
                "scene", scene,
                "code", code,
                "runExample", runExample,
                "variation", variation);
    }
}
