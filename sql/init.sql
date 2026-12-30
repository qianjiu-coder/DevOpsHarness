-- =====================================================================
-- MiniHarness (轻量级 AI 辅助软件交付、策略门禁与灰度回滚平台) - 全量初始化脚本 (Week 1 ~ Week 3)
-- 适用版本: MySQL 8.0+ (兼容 MySQL 5.7+)
-- =====================================================================

CREATE DATABASE IF NOT EXISTS `mini_harness`
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

USE `mini_harness`;

DROP TABLE IF EXISTS `t_canary_release`;
DROP TABLE IF EXISTS `t_pipeline_approval`;
DROP TABLE IF EXISTS `t_pipeline_step`;
DROP TABLE IF EXISTS `t_pipeline_run`;
DROP TABLE IF EXISTS `t_project`;

-- ----------------------------
-- 1. 项目配置表 (t_project)
-- ----------------------------
CREATE TABLE `t_project` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `name` VARCHAR(64) NOT NULL COMMENT '项目名称，如 order-service',
  `description` VARCHAR(255) DEFAULT NULL COMMENT '项目简要描述',
  `work_dir` VARCHAR(255) NOT NULL COMMENT '本机项目工作目录，如 D:/xfg/Harness',
  `steps_config` TEXT NOT NULL COMMENT '构建步骤JSON数组',
  `env_type` VARCHAR(16) NOT NULL DEFAULT 'DEV' COMMENT '目标发布环境: DEV / STAGING / PROD',
  `require_approval` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '项目级强制人工审批开关: 0-否, 1-是',
  `sandbox_mode` VARCHAR(24) NOT NULL DEFAULT 'HOST' COMMENT '沙箱隔离模式: HOST / DOCKER_AUTO / DOCKER',
  `docker_image` VARCHAR(128) NOT NULL DEFAULT 'maven:3.9.6-eclipse-temurin-17' COMMENT '默认Docker构建基础镜像',
  `docker_cpu_limit` VARCHAR(16) NOT NULL DEFAULT '1.0' COMMENT 'Docker容器CPU核数上限(--cpus)',
  `docker_mem_limit` VARCHAR(16) NOT NULL DEFAULT '512m' COMMENT 'Docker容器内存上限(--memory)',
  `docker_network` VARCHAR(32) NOT NULL DEFAULT 'bridge' COMMENT 'Docker网络隔离模式: bridge / none',
  `canary_enabled` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否启用金丝雀灰度发布: 0-否, 1-是',
  `canary_weight` INT NOT NULL DEFAULT 5 COMMENT '初始金丝雀灰度分流比例(1~50，默认5%)',
  `error_threshold_pct` DOUBLE NOT NULL DEFAULT 10.0 COMMENT '触发自动回滚的灰度报错率红线百分比',
  `min_sample_size` INT NOT NULL DEFAULT 5 COMMENT '触发错误率熔断判定的最小灰度样本请求数',
  `canary_observe_seconds` INT NOT NULL DEFAULT 8 COMMENT '灰度自动流量观测窗口时长(秒)',
  `stable_version` VARCHAR(64) NOT NULL DEFAULT 'v1.0.0-stable' COMMENT '当前线上基线稳定版本号',
  `canary_version` VARCHAR(64) NOT NULL DEFAULT 'v1.1.0-canary' COMMENT '待灰度验证的新版本号',
  `mock_canary_fault_rate` INT NOT NULL DEFAULT 0 COMMENT '灰度演练故障注入率(0~100%)',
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
  `status` VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT '运行状态: PENDING / RUNNING / WAITING_APPROVAL / CANARY_RUNNING / ROLLED_BACK / BLOCKED / REJECTED / SUCCESS / FAILED',
  `trigger_by` VARCHAR(32) NOT NULL DEFAULT 'MANUAL' COMMENT '触发方式: MANUAL / WEBHOOK',
  `env_type` VARCHAR(16) NOT NULL DEFAULT 'DEV' COMMENT '本次运行环境快照: DEV / STAGING / PROD',
  `sandbox_mode` VARCHAR(24) NOT NULL DEFAULT 'HOST' COMMENT '本次运行沙箱模式快照',
  `current_step_order` INT NOT NULL DEFAULT 0 COMMENT '当前推进/挂起所在的步骤序号(从1开始)',
  `policy_decision` VARCHAR(24) NOT NULL DEFAULT 'PASS' COMMENT '责任链门禁裁决: PASS / REQUIRE_APPROVAL / BLOCK',
  `policy_report` TEXT DEFAULT NULL COMMENT '责任链各节点策略校验明细JSON',
  `duration_ms` BIGINT NOT NULL DEFAULT 0 COMMENT '总耗时(毫秒)',
  `error_summary` TEXT DEFAULT NULL COMMENT '失败步骤、门禁阻断或灰度回滚摘要',
  `ai_diagnosis` TEXT DEFAULT NULL COMMENT 'AI 自动生成的故障/回滚原因与修复建议',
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
  `step_name` VARCHAR(64) NOT NULL COMMENT '步骤名称',
  `command` VARCHAR(500) NOT NULL COMMENT '实际执行的业务构建命令',
  `require_approval` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '步前人工审批卡点: 0-否, 1-是',
  `sandbox_mode` VARCHAR(24) NOT NULL DEFAULT 'HOST' COMMENT '实际执行隔离模式: HOST / DOCKER / DOCKER_FALLBACK',
  `docker_image` VARCHAR(128) DEFAULT NULL COMMENT '容器模式下使用的镜像',
  `container_cmd` VARCHAR(1000) DEFAULT NULL COMMENT '实际生成的受控容器执行命令摘要',
  `status` VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT '步骤状态: PENDING / RUNNING / WAITING_APPROVAL / SUCCESS / FAILED / SKIPPED',
  `exit_code` INT DEFAULT NULL COMMENT '进程退出码 (0代表成功，非0代表失败)',
  `log_content` LONGTEXT DEFAULT NULL COMMENT '该步骤完整控制台输出日志',
  `duration_ms` BIGINT NOT NULL DEFAULT 0 COMMENT '步骤耗时(毫秒)',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_run_id` (`run_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='流水线步骤执行明细表';

-- ----------------------------
-- 4. 人工审批单据与审计留痕表 (t_pipeline_approval)
-- ----------------------------
CREATE TABLE `t_pipeline_approval` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '审批单ID',
  `run_id` BIGINT NOT NULL COMMENT '关联 t_pipeline_run.id',
  `step_order` INT NOT NULL DEFAULT 1 COMMENT '挂起断点对应的步骤序号',
  `gate_type` VARCHAR(24) NOT NULL DEFAULT 'POLICY_GATE' COMMENT '卡点类型: POLICY_GATE / STEP_GATE',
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

-- ----------------------------
-- 5. 金丝雀灰度发布单与实时健康指标审计表 (t_canary_release)
-- ----------------------------
CREATE TABLE `t_canary_release` (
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

-- ----------------------------
-- 初始化示例项目数据
-- ----------------------------
INSERT INTO `t_project` (`name`, `description`, `work_dir`, `steps_config`, `env_type`, `require_approval`, `sandbox_mode`, `docker_image`)
VALUES (
  'mini-harness-self-check',
  '本机自检示例项目：校验 JDK 与 Maven 编译环境',
  'D:/xfg/Harness',
  '[{"name":"检查JDK版本","cmd":"java -version"},{"name":"检查Maven编译","cmd":"mvn test-compile"}]',
  'DEV',
  0,
  'HOST',
  'maven:3.9.6-eclipse-temurin-17'
);
