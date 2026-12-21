package com.example.learning.search;

import com.example.learning.resource.entity.ResourceEntity;
import com.example.learning.resource.repository.ResourceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 搜索接口集成测试：Controller → Service → 倒排索引 → 高亮。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("demo")
class ResourceSearchIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ResourceRepository resourceRepository;

    @Autowired
    private ResourceSearchService resourceSearchService;

    @BeforeEach
    void setUp() {
        resourceRepository.deleteAll();
        resourceSearchService.rebuild();
        save("红色手机壳", "这款红色手机壳适配主流机型。", ResourceEntity.ResourceType.DOC);
        save("递归算法入门", "递归是函数调用自身，需要终止条件。", ResourceEntity.ResourceType.DOC);
    }

    @Test
    @DisplayName("GET /api/resources/search 返回高亮片段与总数")
    void searchEndpoint() throws Exception {
        mockMvc.perform(get("/api/resources/search")
                        .param("keyword", "手机")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].topic").value("红色手机壳"))
                .andExpect(jsonPath("$.data.items[0].snippet", containsString("<em>手机</em>")))
                .andExpect(jsonPath("$.data.items[0].snippet", not(containsString("\"text\""))));
    }

    @Test
    @DisplayName("联想接口返回主题，零结果时给出纠错词")
    void suggestAndDidYouMean() throws Exception {
        mockMvc.perform(get("/api/resources/suggest").param("prefix", "手机"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].text", containsString("手机")));

        mockMvc.perform(get("/api/resources/search")
                        .param("keyword", "手里壳壳")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.didYouMean", notNullValue()));
    }

    @Test
    @DisplayName("游标翻页由 nextCursor 接力")
    void cursorPagination() throws Exception {
        for (int i = 0; i < 12; i++) {
            save("分页测试 " + i, "第 " + i + " 条分页测试资源。", ResourceEntity.ResourceType.READING);
        }
        resourceSearchService.rebuild();

        mockMvc.perform(get("/api/resources/search")
                        .param("keyword", "分页测试")
                        .param("sort", "latest")
                        .param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(12))
                .andExpect(jsonPath("$.data.items.length()").value(5))
                .andExpect(jsonPath("$.data.nextCursor", notNullValue()));
    }

    private void save(String topic, String content, ResourceEntity.ResourceType type) {
        ResourceEntity entity = new ResourceEntity();
        entity.setType(type);
        entity.setTopic(topic);
        entity.setDifficulty("medium");
        entity.setStudentId(1L);
        entity.setContentJson("{\"text\":\"" + content + "\"}");
        entity.setMetaJson("[]");
        entity.setCreatedAt(Instant.now());
        resourceSearchService.index(resourceRepository.save(entity));
    }
}
