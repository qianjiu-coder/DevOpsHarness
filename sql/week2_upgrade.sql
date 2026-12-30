-- =====================================================================
-- MiniHarness · Week 2 增量升级脚本 (兼容已有 Week 1 数据，可安全执行)
-- 新增能力: 责任链发布策略门禁 + 人工审批挂起断点续跑 + Docker 容器沙箱隔离
-- =====================================================================

USE `mini_harness`;

-- 1. 扩展项目配置表 t_project：增加环境类型、审批策略与 Docker 容器配额配置
ALTER TABLE `t_project`
  ADD COLUMN `env_type` VARCHAR(16) NOT NULL DEFAULT 'DEV' COMMENT '目标发布环境: DEV / STAGING / PROD' AFTER `steps_config`,
  ADD COLUMN `require_approval` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '项目级强制人工审批开关: 0-否, 1-是' AFTER `env_type`,
  ADD COLUMN `sandbox_mode` VARCHAR(24) NOT NULL DEFAULT 'HOST' COMMENT '沙箱隔离模式: HOST / DOCKER_AUTO / DOCKER' AFTER `require_approval`,
  ADD COLUMN `docker_image` VARCHAR(128) NOT NULL DEFAULT 'maven:3.9.6-eclipse-temurin-17' COMMENT '默认Docker构建基础镜像' AFTER `sandbox_mode`,
  ADD COLUMN `docker_cpu_limit` VARCHAR(16) NOT NULL DEFAULT '1.0' COMMENT 'Docker容器CPU核数上限(--cpus)' AFTER `docker_image`,
  ADD COLUMN `docker_mem_limit` VARCHAR(16) NOT NULL DEFAULT '512m' COMMENT 'Docker容器内存上限(--memory)' AFTER `docker_cpu_limit`,
  ADD COLUMN `docker_network` VARCHAR(32) NOT NULL DEFAULT 'bridge' COMMENT 'Docker网络隔离模式: bridge / none' AFTER `docker_mem_limit`;

-- 2. 扩展流水线运行主表 t_pipeline_run：支持门禁审计报告与挂起断点序号
ALTER TABLE `t_pipeline_run`
  MODIFY COLUMN `status` VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT '运行状态: PENDING / RUNNING / WAITING_APPROVAL / BLOCKED / REJECTED / SUCCESS / FAILED',
  ADD COLUMN `env_type` VARCHAR(16) NOT NULL DEFAULT 'DEV' COMMENT '本次运行环境快照: DEV / STAGING / PROD' AFTER `trigger_by`,
  ADD COLUMN `sandbox_mode` VARCHAR(24) NOT NULL DEFAULT 'HOST' COMMENT '本次运行沙箱模式快照' AFTER `env_type`,
  ADD COLUMN `current_step_order` INT NOT NULL DEFAULT 0 COMMENT '当前推进/挂起所在的步骤序号(从1开始)' AFTER `sandbox_mode`,
  ADD COLUMN `policy_decision` VARCHAR(24) NOT NULL DEFAULT 'PASS' COMMENT '责任链门禁裁决: PASS / REQUIRE_APPROVAL / BLOCK' AFTER `current_step_order`,
  ADD COLUMN `policy_report` TEXT DEFAULT NULL COMMENT '责任链各节点策略校验明细JSON' AFTER `policy_decision`;

-- 3. 扩展步骤明细表 t_pipeline_step：支持步骤级卡点标记与容器执行审计
ALTER TABLE `t_pipeline_step`
  MODIFY COLUMN `status` VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT '步骤状态: PENDING / RUNNING / WAITING_APPROVAL / SUCCESS / FAILED / SKIPPED',
  ADD COLUMN `require_approval` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '步前人工审批卡点: 0-否, 1-是' AFTER `command`,
  ADD COLUMN `sandbox_mode` VARCHAR(24) NOT NULL DEFAULT 'HOST' COMMENT '实际执行隔离模式: HOST / DOCKER / DOCKER_FALLBACK' AFTER `require_approval`,
  ADD COLUMN `docker_image` VARCHAR(128) DEFAULT NULL COMMENT '容器模式下使用的镜像' AFTER `sandbox_mode`,
  ADD COLUMN `container_cmd` VARCHAR(1000) DEFAULT NULL COMMENT '实际生成的受控容器执行命令摘要' AFTER `docker_image`;

-- 4. 新建人工审批单据与审计留痕表 t_pipeline_approval
CREATE TABLE IF NOT EXISTS `t_pipeline_approval` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '审批单ID',
  `run_id` BIGINT NOT NULL COMMENT '关联 t_pipeline_run.id',
  `step_order` INT NOT NULL DEFAULT 1 COMMENT '挂起断点对应的步骤序号',
  `gate_type` VARCHAR(24) NOT NULL DEFAULT 'POLICY_GATE' COMMENT '卡点类型: POLICY_GATE(策略门禁升级) / STEP_GATE(步骤卡点)',
  `status` VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '审批状态: PENDING / APPROVED / REJECTED / EXPIRED',
  `suspend_reason` VARCHAR(500) NOT NULL COMMENT '触发挂起的原因描述',
  `approver` VARCHAR(64) DEFAULT NULL COMMENT '审批操作人',
  `approval_comment` VARCHAR(500) DEFAULT NULL COMMENT '审批意见或驳回理由',
  `expire_time` DATETIME NOT NULL COMMENT '审批超时截止时间',
  `decide_time` DATETIME DEFAULT NULL COMMENT '审批裁决时间',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '挂起创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_run_id` (`run_id`),
  KEY `idx_status_expire` (`status`, `expire_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='流水线人工审批挂起与审计表';
