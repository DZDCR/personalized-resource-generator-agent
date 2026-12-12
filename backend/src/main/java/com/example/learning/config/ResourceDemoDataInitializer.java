package com.example.learning.config;

import com.example.learning.entity.ResourceEntity;
import com.example.learning.repository.ResourceRepository;
import com.example.learning.search.ResourceSearchService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * 资源检索演示数据：仅在 demo profile 下写入，便于直接体验搜索联想、高亮与筛选。
 * 生产环境保持 app.resource.seed-demo=false（默认关闭）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.resource", name = "seed-demo", havingValue = "true")
public class ResourceDemoDataInitializer implements ApplicationRunner {

    private final ResourceRepository resourceRepository;
    private final ResourceSearchService resourceSearchService;

    private record Seed(ResourceEntity.ResourceType type, String topic, String difficulty, String content) {
    }

    @Override
    public void run(ApplicationArguments args) {
        if (resourceRepository.count() > 0) {
            return;
        }

        List<Seed> seeds = List.of(
                new Seed(ResourceEntity.ResourceType.DOC, "递归算法", "easy",
                        "{\"text\":\"递归算法通过函数调用自身来分解问题，必须设置终止条件，否则会栈溢出。阶乘、斐波那契和树的遍历都是经典递归案例。\"}"),
                new Seed(ResourceEntity.ResourceType.MINDMAP, "递归算法", "easy",
                        "{\"text\":\"递归算法思维导图：基线条件、递归条件、调用栈、尾递归优化、树与图遍历。\"}"),
                new Seed(ResourceEntity.ResourceType.QUIZ, "动态规划", "medium",
                        "{\"text\":\"动态规划题目：爬楼梯的状态转移方程是什么？选项：dp[n]=dp[n-1]+dp[n-2]。解析：当前状态由前两个状态转移而来。\"}"),
                new Seed(ResourceEntity.ResourceType.READING, "数据库索引", "medium",
                        "{\"text\":\"数据库索引通过 B+ 树组织数据页，联合索引遵循最左前缀原则，覆盖索引可以避免回表查询。\"}"),
                new Seed(ResourceEntity.ResourceType.VIDEO_SCRIPT, "HTTP 缓存", "hard",
                        "{\"text\":\"HTTP 缓存讲解脚本：强缓存使用 Cache-Control 与 Expires，协商缓存使用 ETag 与 Last-Modified，命中后返回 304。\"}"),
                new Seed(ResourceEntity.ResourceType.CODE, "Java 并发编程", "hard",
                        "{\"text\":\"Java 并发编程示例：使用 ReentrantLock 保护共享计数器，tryLock 避免死锁，线程池通过 ThreadPoolExecutor 管理任务队列。\"}"),
                new Seed(ResourceEntity.ResourceType.DOC, "红黑树", "hard",
                        "{\"text\":\"红黑树是一种自平衡二叉搜索树，通过颜色约束和旋转维持近似平衡，Java TreeMap 的底层实现就是红黑树。\"}"),
                new Seed(ResourceEntity.ResourceType.QUIZ, "手机摄影", "easy",
                        "{\"text\":\"手机摄影构图练习：三分法、引导线、对称构图。红色手机壳在画面中可以作为视觉焦点。\"}")
        );

        Instant base = Instant.now().minusSeconds(60L * 60 * 24 * 7);
        int index = 0;
        for (Seed seed : seeds) {
            ResourceEntity entity = new ResourceEntity();
            entity.setType(seed.type());
            entity.setTopic(seed.topic());
            entity.setDifficulty(seed.difficulty());
            entity.setStudentId(1L);
            entity.setContentJson(seed.content());
            entity.setMetaJson("{\"knowledgePoints\":[\"" + seed.topic() + "\"]}");
            entity.setCreatedAt(base.plusSeconds(3600L * index));
            ResourceEntity saved = resourceRepository.save(entity);
            resourceSearchService.index(saved);
            index++;
        }
        log.info("资源检索演示数据已写入 {} 条", seeds.size());
    }
}
