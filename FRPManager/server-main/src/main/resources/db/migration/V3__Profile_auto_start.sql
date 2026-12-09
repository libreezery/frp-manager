--
-- V3：配置档案增加「自启」标记
--
-- 用途：管理台启动时自动拉起标记了自启的档案，并由后台心跳每 N 分钟检查一次它是否还在运行。
-- 为什么是独立迁移：V1/V2 已发布不可改（checksum 校验），新增列一律往后加版本号。
-- 幂等性：SQLite 的 ADD COLUMN 没有 IF NOT EXISTS，但这一列从未在历史库里存在过，
-- 因此每个库只会执行一次；老库（baseline 到 0）会依次跑 V1 → V2 → 本脚本，同样安全。
--
ALTER TABLE frp_profile ADD COLUMN auto_start INTEGER NOT NULL DEFAULT 0;
