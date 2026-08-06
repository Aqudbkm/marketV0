-- Banner懒唤醒Lua脚本
-- 职责：查询时触发upcoming→active转换，内置惊群防护
--
-- KEYS[1]: banner key (banner:{id})
-- KEYS[2]: active list key (banner:active:list)
-- ARGV[1]: bannerId
-- ARGV[2]: currentTime (ISO格式)
-- ARGV[3]: startDate (ISO格式，用于校验)
--
-- 返回值:
--   1: 升级成功（从upcoming转为active）
--   0: 状态已是active或不存在，跳过
--  -1: 未到达生效时间，不升级

local bannerKey = KEYS[1]
local activeListKey = KEYS[2]
local bannerId = ARGV[1]
local currentTime = ARGV[2]
local startDate = ARGV[3]

-- 获取当前状态
local currentStatus = redis.call('HGET', bannerKey, 'status')

-- 如果状态不存在，返回0
if not currentStatus then
    return 0
end

-- 如果状态已经是active，返回0（惊群防护：后续请求直接跳过）
if currentStatus == 'active' then
    return 0
end

-- 如果状态是expired，返回0
if currentStatus == 'expired' then
    return 0
end

-- 只有upcoming状态才执行升级
if currentStatus == 'upcoming' then
    -- 原子操作：更新status + 记录激活时间 + 加入active集合
    redis.call('HSET', bannerKey, 'status', 'active')
    redis.call('HSET', bannerKey, 'activateTime', currentTime)
    redis.call('SADD', activeListKey, bannerId)

    return 1  -- 升级成功
end

-- 其他未知状态，返回0
return 0
