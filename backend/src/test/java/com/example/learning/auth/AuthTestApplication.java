package com.example.learning.auth;

import com.example.learning.common.GlobalExceptionHandler;
import com.example.learning.profile.entity.StudentEntity;
import com.example.learning.profile.repository.StudentRepository;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * 仅装载 auth 模块的测试引导类，避免测试依赖 PostgreSQL/Redis/Neo4j/RabbitMQ。
 */
@SpringBootApplication(
        scanBasePackages = "com.example.learning.auth",
        excludeName = {
                "org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration",
                "org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration",
                "org.springframework.boot.autoconfigure.neo4j.Neo4jAutoConfiguration",
                "org.springframework.boot.autoconfigure.data.neo4j.Neo4jDataAutoConfiguration",
                "org.springframework.boot.autoconfigure.data.neo4j.Neo4jRepositoriesAutoConfiguration",
                "org.springframework.boot.autoconfigure.amqp.RabbitAutoConfiguration"
        })
// AuthDataInitializer / AuthService 依赖 students 表的 StudentRepository，
// 测试引导类只扫描 auth 包时需显式补上这个 repository 与其 entity。
@EnableJpaRepositories(basePackages = "com.example.learning.auth.repository",
        basePackageClasses = StudentRepository.class)
@EntityScan(basePackages = "com.example.learning.auth.entity",
        basePackageClasses = StudentEntity.class)
@Import(GlobalExceptionHandler.class)
@Profile("test")
public class AuthTestApplication {
}
