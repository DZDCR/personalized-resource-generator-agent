package com.example.learning.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.List;

/**
 * Redis Lua 脚本注册。
 *
 * <p>为什么用 Lua：Redis 执行脚本时是单线程、不可中断的，
 * "读令牌 → 算令牌 → 写令牌" 三步在服务端一次完成，
 * 多个实例并发请求时不会出现读-改-写竞态，也不需要分布式锁。
 */
@Configuration
public class RedisScriptConfig {

    /** 令牌桶：返回 {allowed, remaining, retryAfterMs} */
    @Bean
    @SuppressWarnings("rawtypes")
    public DefaultRedisScript<List> tokenBucketScript() {
        DefaultRedisScript<List> script = new DefaultRedisScript<>();
        script.setLocation(new ClassPathResource("lua/token_bucket.lua"));
        script.setResultType(List.class);
        return script;
    }

    /** 分布式信号量抢占：返回 1/0 */
    @Bean
    public DefaultRedisScript<Long> semaphoreAcquireScript() {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setLocation(new ClassPathResource("lua/semaphore_acquire.lua"));
        script.setResultType(Long.class);
        return script;
    }
}
