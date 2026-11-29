-- 分布式信号量：抢占一个并发名额（ZSET，score = 租约到期时间）
-- KEYS[1] 信号量 key，例如 sem:llm:concurrency
-- ARGV[1] maxPermits 最大并发数
-- ARGV[2] permitId   本次占用的唯一票据（UUID）
-- ARGV[3] nowMillis  当前毫秒时间戳
-- ARGV[4] leaseMillis 租约时长
-- 返回 1 = 抢占成功，0 = 已满

local maxPermits = tonumber(ARGV[1])
local permitId = ARGV[2]
local now = tonumber(ARGV[3])
local leaseMillis = tonumber(ARGV[4])

-- 先清理过期的票据：持有者宕机时并发额度会自动释放，避免死锁
redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', now)

local used = redis.call('ZCARD', KEYS[1])
if used >= maxPermits then
    return 0
end

redis.call('ZADD', KEYS[1], now + leaseMillis, permitId)
redis.call('PEXPIRE', KEYS[1], leaseMillis + 1000)
return 1
