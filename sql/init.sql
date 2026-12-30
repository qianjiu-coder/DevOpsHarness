-- =====================================================================
-- MiniHarness (轻量级 AI 辅助软件交付与发布平台) - Day 1 初始化数据库脚本
-- 适用版本: MySQL 8.0+ (兼容 MySQL 5.7+)
-- =====================================================================

CREATE DATABASE IF NOT EXISTS `mini_harness`
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

USE `mini_harness`;

-- ----------------------------
-- 1. 项目配置表 (t_project)
-- ----------------------------
DROP TABLE IF EXISTS `t_pipeline_step`;
DROP TABLE IF EXISTS `t_pipeline_run`;
DROP TABLE IF EXISTS `t_project`;

CREATE TABLE `t_project` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `name` VARCHAR(64) NOT NULL COMMENT '项目名称，如 order-service',
  `description` VARCHAR(255) DEFAULT NULL COMMENT '项目简要描述',
  `work_dir` VARCHAR(255) NOT NULL COMMENT '本机项目工作目录，如 D:/xfg/Harness',
  `steps_config` TEXT NOT NULL COMMENT '构建步骤JSON数组，如 [{"name":"环境检查","cmd":"java -version"}]',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_project_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='交付项目配置表';

-- ----------------------------
-- 2. 流水线运行记录主表 (t_pipeline_run)
-- ----------------------------
CREATE TABLE `t_pipeline_run` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '运行ID (runId)',
  `project_id` BIGINT NOT NULL COMMENT '关联 t_project.id',
  `status` VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '运行状态: PENDING / RUNNING / SUCCESS / FAILED',
  `trigger_by` VARCHAR(32) NOT NULL DEFAULT 'MANUAL' COMMENT '触发方式: MANUAL / WEBHOOK',
  `duration_ms` BIGINT NOT NULL DEFAULT 0 COMMENT '总耗时(毫秒)',
  `error_summary` TEXT DEFAULT NULL COMMENT '失败步骤末尾错误日志摘要',
  `ai_diagnosis` TEXT DEFAULT NULL COMMENT 'AI 自动生成的故障原因与修复建议',
  `start_time` DATETIME DEFAULT NULL COMMENT '开始执行时间',
  `end_time` DATETIME DEFAULT NULL COMMENT '结束执行时间',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '记录创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_project_id` (`project_id`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='流水线运行记录主表';

-- ----------------------------
-- 3. 流水线步骤执行明细表 (t_pipeline_step)
-- ----------------------------
CREATE TABLE `t_pipeline_step` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '步骤记录ID',
  `run_id` BIGINT NOT NULL COMMENT '关联 t_pipeline_run.id',
  `step_order` INT NOT NULL COMMENT '步骤执行顺序: 1, 2, 3...',
  `step_name` VARCHAR(64) NOT NULL COMMENT '步骤名称，如 环境校验 / 单元测试',
  `command` VARCHAR(500) NOT NULL COMMENT '本机实际执行的命令',
  `status` VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '步骤状态: PENDING / RUNNING / SUCCESS / FAILED',
  `exit_code` INT DEFAULT NULL COMMENT '进程退出码 (0代表成功，非0代表失败)',
  `log_content` LONGTEXT DEFAULT NULL COMMENT '该步骤完整控制台输出日志',
  `duration_ms` BIGINT NOT NULL DEFAULT 0 COMMENT '步骤耗时(毫秒)',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_run_id` (`run_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='流水线步骤执行明细表';

-- ----------------------------
-- 初始化 1 条开箱即用的本地示例项目数据 (Day 1 启动即可查出)
-- ----------------------------
INSERT INTO `t_project` (`name`, `description`, `work_dir`, `steps_config`)
VALUES (
  'mini-harness-self-check',
  '本机自检示例项目：校验 JDK 与 Maven 编译环境',
  'D:/xfg/Harness',
  '[{"name":"检查JDK版本","cmd":"java -version"},{"name":"检查Maven编译","cmd":"mvn test-compile"}]'
);
