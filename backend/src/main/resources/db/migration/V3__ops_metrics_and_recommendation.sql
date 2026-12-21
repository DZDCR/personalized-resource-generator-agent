-- 消息队列监控采样 + Kafka 实时推荐结果。
-- 两张采样表按「维度」拆开：队列指标是每个队列一行，任务/限流计数是全局快照一行，
-- 若把全局计数塞进每个队列行会造成同一采集时刻重复三份，查趋势时还得去重。

-- ---------- 队列指标采样：一行 = 一次采样 × 一个队列 ----------
create table mq_metric_sample (
    id bigint not null auto_increment,
    sampled_at datetime(6) not null,
    queue_name varchar(128) not null,
    ready_count bigint not null,
    unacked_count bigint not null,
    consumers int not null,
    publish_rate double not null,
    deliver_rate double not null,
    -- 该行数据是否来自降级路径（Management API 不可用，走 AmqpAdmin）
    degraded bit not null,
    primary key (id)
) engine=InnoDB default charset=utf8mb4;

create index idx_mq_metric_sample_queue_time on mq_metric_sample (queue_name, sampled_at);

-- ---------- 任务 / 限流计数快照：一行 = 一次采样 ----------
create table mq_task_stat_sample (
    id bigint not null auto_increment,
    sampled_at datetime(6) not null,
    submitted bigint not null,
    done bigint not null,
    failed bigint not null,
    allowed bigint not null,
    denied bigint not null,
    bucket_tokens double not null,
    degraded bit not null,
    primary key (id)
) engine=InnoDB default charset=utf8mb4;

create index idx_mq_task_stat_sample_time on mq_task_stat_sample (sampled_at);

-- ---------- Kafka 学习事件算出的推荐结果（排查用，缓存才是读路径） ----------
create table recommendation_result (
    id bigint not null auto_increment,
    student_id bigint not null,
    resource_id bigint not null,
    topic varchar(128),
    resource_type varchar(32),
    difficulty varchar(16),
    score double not null,
    reason varchar(512),
    trigger_event varchar(64),
    created_at datetime(6) not null,
    primary key (id)
) engine=InnoDB default charset=utf8mb4;

create index idx_recommendation_student_time on recommendation_result (student_id, created_at);
