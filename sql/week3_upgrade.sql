-- =====================================================================
-- MiniHarness · Week 3 增量升级脚本 (兼容已有 Week 1 & Week 2 数据)
-- 新增能力: 5% 金丝雀灰度分流 (一致性哈希粘性路由) + SLO 报错超标毫秒级自动回滚
-- =====================================================================

USE `mini_harness`;

-- 1. 扩展项目配置表 t_project：增加金丝雀灰度权重、错误率熔断红线与最小样本数配置
ALTER TABLE `t_project`
  ADD COLUMN `canary_enabled` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否启用金丝雀灰度发布: 0-否, 1-是' AFTER `docker_network`,
  ADD COLUMN `canary_weight` INT NOT NULL DEFAULT 5 COMMENT '初始金丝雀灰度分流比例(1~50，默认5%)' AFTER `canary_enabled`,
  ADD COLUMN `error_threshold_pct` DOUBLE NOT NULL DEFAULT 10.0 COMMENT '触发自动回滚的灰度报错率红线百分比(如10.0代表10%)' AFTER `canary_weight`,
  ADD COLUMN `min_sample_size` INT NOT NULL DEFAULT 5 COMMENT '触发错误率熔断判定的最小灰度样本请求数(防冷启动误杀)' AFTER `error_threshold_pct`,
  ADD COLUMN `canary_observe_seconds` INT NOT NULL DEFAULT 8 COMMENT '灰度自动流量观测窗口时长(秒)' AFTER `min_sample_size`,
  ADD COLUMN `stable_version` VARCHAR(64) NOT NULL DEFAULT 'v1.0.0-stable' COMMENT '当前线上基线稳定版本号' AFTER `canary_observe_seconds`,
  ADD COLUMN `canary_version` VARCHAR(64) NOT NULL DEFAULT 'v1.1.0-canary' COMMENT '待灰度验证的新版本号' AFTER `stable_version`,
  ADD COLUMN `mock_canary_fault_rate` INT NOT NULL DEFAULT 0 COMMENT '灰度演练故障注入率(0~100%，0为正常健康版本)' AFTER `canary_version`;

-- 2. 新建金丝雀灰度发布单与实时健康指标审计表 t_canary_release
CREATE TABLE IF NOT EXISTS `t_canary_release` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '灰度发布单ID',
  `run_id` BIGINT NOT NULL COMMENT '关联 t_pipeline_run.id',
  `project_id` BIGINT NOT NULL COMMENT '关联 t_project.id',
  `stable_version` VARCHAR(64) NOT NULL COMMENT '基线稳定版标识',
  `canary_version` VARCHAR(64) NOT NULL COMMENT '金丝雀新版标识',
  `initial_weight` INT NOT NULL DEFAULT 5 COMMENT '初始灰度分流百分比(默认5%)',
  `canary_weight` INT NOT NULL DEFAULT 5 COMMENT '当前生效灰度分流百分比(回滚置0，全量转正置100)',
  `error_threshold_pct` DOUBLE NOT NULL DEFAULT 10.0 COMMENT '报错率自动回滚红线百分比',
  `min_sample_size` INT NOT NULL DEFAULT 5 COMMENT '最小置信样本请求数',
  `status` VARCHAR(24) NOT NULL DEFAULT 'CANARY_RUNNING' COMMENT '灰度状态: CANARY_RUNNING / PROMOTED / ROLLED_BACK',
  `total_requests` BIGINT NOT NULL DEFAULT 0 COMMENT '观测窗口总请求数',
  `stable_requests` BIGINT NOT NULL DEFAULT 0 COMMENT '路由至基线稳定版请求数',
  `stable_errors` BIGINT NOT NULL DEFAULT 0 COMMENT '基线稳定版报错数',
  `canary_requests` BIGINT NOT NULL DEFAULT 0 COMMENT '路由至金丝雀新版请求数',
  `canary_errors` BIGINT NOT NULL DEFAULT 0 COMMENT '金丝雀新版5xx异常报错数',
  `canary_error_rate` DOUBLE NOT NULL DEFAULT 0.0 COMMENT '金丝雀实时错误率百分比(0~100)',
  `canary_avg_latency_ms` BIGINT NOT NULL DEFAULT 0 COMMENT '金丝雀平均响应延迟(ms)',
  `rollback_reason` VARCHAR(500) DEFAULT NULL COMMENT '触发自动熔断回滚或人工回滚的原因说明',
  `sample_error_log` VARCHAR(500) DEFAULT NULL COMMENT '捕获的金丝雀代表性报错堆栈摘要',
  `start_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '灰度启动时间',
  `end_time` DATETIME DEFAULT NULL COMMENT '灰度转正或回滚完成时间',
  `update_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_run_id` (`run_id`),
  KEY `idx_project_status` (`project_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='金丝雀灰度分流与自动回滚审计表';
