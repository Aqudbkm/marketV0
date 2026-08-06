-- Banner僵尸清理Lua脚本
-- 职责：清理长时间未唤醒的upcoming banner
--
-- KEYS[1]: banner key (banner:{id})
-- ARGV[1]: expireThreshold (过期时间阈值，ISO格式)
--
-- 返回值:
--   1: 删除成功（是僵尸banner）
--   0: 未删除（不是僵尸或不存在）

local bannerKey = KEYS[1]
local expireThreshold = ARGV[1]

-- 获取当前状态和startDate
local currentStatus = redis.call('HGET', bannerKey, 'status')
local startDate = redis.call('HGET', bannerKey, 'startDate')

-- 如果key不存在，返回0
if not currentStatus then
    return 0
end

-- 只处理upcoming状态的banner
if currentStatus ~= 'upcoming' then
    return 0
end

-- 检查startDate是否已过期超过阈值
-- 注意：Redis中存储的是ISO格式字符串，需要比较
if startDate and startDate < expireThreshold then
    -- 是僵尸banner，直接删除
    redis.call('DEL', bannerKey)
    return 1  -- 删除成功
end

return 0  -- 未删除
