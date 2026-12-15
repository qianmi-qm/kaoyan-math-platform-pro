-- 存量库升级：为 review_schedule 增加 DSR 调度所需字段（一次性执行）
-- 新建库无需执行本脚本，直接跑 schema.sql 即可（已包含这三列）。
--
-- 执行：mysql -u<user> -p <db> < upgrade-v4-dsr.sql
-- 注意：MySQL 的 ALTER TABLE 不支持 ADD COLUMN IF NOT EXISTS，
--       若重复执行报 Duplicate column name，说明已经升级过，可忽略。

ALTER TABLE review_schedule
  ADD COLUMN difficulty       DOUBLE NULL COMMENT 'DSR 难度 1~10，NULL 表示存量数据未迁移' AFTER completed_at,
  ADD COLUMN stability        DOUBLE NULL COMMENT 'DSR 记忆稳定度（天），NULL 表示存量数据未迁移' AFTER difficulty,
  ADD COLUMN last_review_date DATE   NULL COMMENT '上次复习日，用于计算保留率' AFTER stability;

-- 可选：把存量 active 记录的稳定度按旧 stage 回填，避免首次进入 DSR 时被当成初始稳定度。
-- 迁移逻辑与 SpacedRepetitionScheduler.stabilityFromLegacyStage 保持一致：1/2/4/7/15 天。
UPDATE review_schedule
SET stability = CASE
        WHEN stage <= 0 THEN 1
        WHEN stage = 1  THEN 2
        WHEN stage = 2  THEN 4
        WHEN stage = 3  THEN 7
        ELSE 15
    END,
    difficulty = 5.0
WHERE status = 0 AND stability IS NULL;
