-- 初始化数据库脚本
-- 创建Banner表

CREATE TABLE IF NOT EXISTS banner (
    banner_id BIGINT PRIMARY KEY AUTO_INCREMENT COMMENT '主键ID',
    start_date DATETIME NOT NULL COMMENT '开始时间',
    end_date DATETIME NOT NULL COMMENT '结束时间',
    version BIGINT DEFAULT 0 COMMENT '版本号（每次更新+1）',
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_time (start_date, end_date),
    INDEX idx_update_time (update_time)
) ENGINE=InnoDB COMMENT='Banner主表（唯一数据源）';

-- 插入测试数据
INSERT INTO banner (banner_id, start_date, end_date, version) VALUES
(1, DATE_ADD(NOW(), INTERVAL -1 DAY), DATE_ADD(NOW(), INTERVAL 7 DAY), 1),
(2, DATE_ADD(NOW(), INTERVAL -2 DAY), DATE_ADD(NOW(), INTERVAL 5 DAY), 1),
(3, DATE_ADD(NOW(), INTERVAL -1 DAY), DATE_ADD(NOW(), INTERVAL 3 DAY), 1);
