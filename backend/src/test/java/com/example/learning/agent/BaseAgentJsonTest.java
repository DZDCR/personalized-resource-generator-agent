package com.example.learning.agent;

import com.example.learning.agent.product.CourseDoc;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BaseAgentJsonTest {

    @Test
    void parsesJsonWhenMarkdownContainsCodeFence() throws Exception {
        String raw = """
                ```json
                {
                  "title": "递归",
                  "markdown": "## 递归\\n\\n```java\\nint f(int n) { return n <= 1 ? 1 : n * f(n - 1); }\\n```\\n\\n结束",
                  "knowledgePoints": ["递归", "基线条件"]
                }
                ```
                """;

        CourseDoc doc = BaseAgent.parseJson(raw, CourseDoc.class);

        assertThat(doc.title()).isEqualTo("递归");
        assertThat(doc.markdown()).contains("```java");
        assertThat(doc.knowledgePoints()).containsExactly("递归", "基线条件");
    }
}
