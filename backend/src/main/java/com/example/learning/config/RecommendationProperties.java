package com.example.learning.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 实时推荐参数（对应 application.yml 的 app.recommendation）。
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.recommendation")
public class RecommendationProperties {

    /** 兴趣衰减半衰期（小时）：越大表示「很久前的行为仍然算数」 */
    private double halfLifeHours = 168;

    /** 单次推荐条数 */
    private int limit = 10;

    /** rec:user:{id} 缓存时长（分钟） */
    private int cacheMinutes = 120;

    /** recommendation_result 明细保留天数 */
    private int resultRetentionDays = 7;
}
