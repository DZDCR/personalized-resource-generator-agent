-- 令牌桶限流脚本（Redis 单线程原子执行，读取-计算-写回不会被并发打断）
-- KEYS[1] 桶 key，例如 rl:api:user:1
-- ARGV[1] capacity        桶容量（允许的瞬时突发量）
-- ARGV[2] replenishRate   每秒补充令牌数（稳态 QPS）
-- ARGV[3] requestedTokens 本次请求消耗的令牌数
-- ARGV[4] nowMillis       当前毫秒时间戳（由应用传入，保证多实例时钟一致）
-- ARGV[5] ttlSeconds      桶空闲过期时间
-- 返回 {是否放行(1/0), 剩余令牌数, 建议重试毫秒数}

local capacity = tonumber(ARGV[1])
local replenishRate = tonumber(ARGV[2])
local requested = tonumber(ARGV[3])
local now = tonumber(ARGV[4])
local ttl = tonumber(ARGV[5])

-- 一次性取出当前令牌数与上次刷新时间
local bucket = redis.call('HMGET', KEYS[1], 'tokens', 'ts')
local tokens = tonumber(bucket[1])
local lastTs = tonumber(bucket[2])

-- 首次访问：桶是满的
if tokens == nil then
    tokens = capacity
    lastTs = now
end

-- 按流逝时间补充令牌，最多补满
local elapsed = math.max(0, now - lastTs) / 1000
tokens = math.min(capacity, tokens + elapsed * replenishRate)

local allowed = 0
local retryAfterMs = 0
if tokens >= requested then
    tokens = tokens - requested
    allowed = 1
else
    -- 还差多少令牌，按补充速率换算成需要等待的时间
    retryAfterMs = math.ceil((requested - tokens) / replenishRate * 1000)
end

redis.call('HSET', KEYS[1], 'tokens', tokens, 'ts', now)
redis.call('EXPIRE', KEYS[1], ttl)

return {allowed, math.floor(tokens), retryAfterMs}
