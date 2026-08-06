-- 统一令牌操作脚本（使用Hash结构，原子操作）
-- KEYS[1]: 令牌桶key
-- ARGV[1]: 请求的令牌数 (1 或 5000)
-- ARGV[2]: 桶容量
-- ARGV[3]: 填充速率(每秒)
-- ARGV[4]: TTL秒数

local key = KEYS[1]
local requested = tonumber(ARGV[1])
local capacity = tonumber(ARGV[2])
local rate = tonumber(ARGV[3])
local ttl = tonumber(ARGV[4])

-- 使用Redis时间，避免应用服务器时钟回拨问题
local time_result = redis.call('TIME')
local now = tonumber(time_result[1]) * 1000 + tonumber(time_result[2]) / 1000  -- 毫秒时间戳

-- 从Hash中获取当前令牌数和上次刷新时间（原子操作）
local data = redis.call('hmget', key, 'current_tokens', 'last_refill')
local current = tonumber(data[1]) or capacity
local last_refill = tonumber(data[2]) or now

-- 计算时间差并填充令牌
local elapsed = (now - last_refill) / 1000
local refill = math.floor(elapsed * rate)
current = math.min(capacity, current + refill)

-- 尝试扣减令牌
if current >= requested then
    current = current - requested
    -- 一次性原子更新所有字段
    redis.call('hmset', key,
        'current_tokens', current,
        'last_refill', now)
    redis.call('expire', key, ttl)
    return {1, current}  -- 成功，返回剩余令牌
else
    -- 令牌不足，更新last_refill（填充计算后的令牌数）
    redis.call('hmset', key,
        'current_tokens', current,
        'last_refill', now)
    redis.call('expire', key, ttl)
    return {0, current}  -- 失败，返回当前令牌
end
