-- =====================================================================
-- MiniHarness (AI 辅助持续集成、策略门禁与真七层反代灰度回滚平台) - 全量数据库初始化脚本
-- =====================================================================

SET NAMES utf8mb4;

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
  `name` VARCHAR(64) NOT NULL COMMENT '项目唯一标识名，如 order-pricing-service',
  `description` VARCHAR(255) DEFAULT NULL COMMENT '项目简要描述',
  `work_dir` VARCHAR(255) NOT NULL COMMENT '本机项目工作目录',
  `git_repo_url` VARCHAR(255) DEFAULT NULL COMMENT 'Git仓库克隆地址(为空则直接使用本地workDir仓库)',
  `git_branch` VARCHAR(64) NOT NULL DEFAULT 'master' COMMENT '目标Git分支',
  `webhook_secret` VARCHAR(128) DEFAULT NULL COMMENT 'Git Webhook验签密钥(支持HMAC-SHA256与Token)',
  `steps_config` TEXT NOT NULL COMMENT '构建步骤JSON数组',
  `env_type` VARCHAR(16) NOT NULL DEFAULT 'DEV' COMMENT '目标发布环境: DEV / STAGING / PROD',
  `require_approval` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '项目级强制人工审批开关: 0-否, 1-是',
  `sandbox_mode` VARCHAR(24) NOT NULL DEFAULT 'HOST' COMMENT '沙箱隔离模式: HOST / DOCKER_AUTO / DOCKER',
  `docker_image` VARCHAR(128) NOT NULL DEFAULT 'maven:3.9.6-eclipse-temurin-17' COMMENT '默认Docker构建基础镜像',
  `docker_cpu_limit` VARCHAR(16) NOT NULL DEFAULT '1.0' COMMENT 'Docker容器CPU核数上限(--cpus)',
  `docker_mem_limit` VARCHAR(16) NOT NULL DEFAULT '512m' COMMENT 'Docker容器内存上限(--memory)',
  `docker_network` VARCHAR(32) NOT NULL DEFAULT 'bridge' COMMENT 'Docker网络隔离模式: bridge / none',
  `deploy_enabled` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '构建成功后是否拉起真实服务进程: 0-仅构建, 1-真进程部署',
  `artifact_path` VARCHAR(255) DEFAULT 'target/demo-order-service.jar' COMMENT '构建产物Jar相对路径',
  `service_args` VARCHAR(255) DEFAULT NULL COMMENT '目标服务进程附加启动参数(如JVM参数)',
  `stable_port` INT NOT NULL DEFAULT 9081 COMMENT '稳定基线实例监听端口',
  `canary_port` INT NOT NULL DEFAULT 9082 COMMENT '金丝雀新实例监听端口',
  `stable_url` VARCHAR(255) NOT NULL DEFAULT 'http://127.0.0.1:9081' COMMENT '基线实例真实HTTP反代上游地址',
  `canary_url` VARCHAR(255) NOT NULL DEFAULT 'http://127.0.0.1:9082' COMMENT '金丝雀实例真实HTTP反代上游地址',
  `health_check_path` VARCHAR(128) NOT NULL DEFAULT '/health' COMMENT '实例真实HTTP健康检查路径',
  `canary_probe_path` VARCHAR(255) NOT NULL DEFAULT '/api/orders/quote?sku=SKU_101&qty=2' COMMENT '灰度期真实HTTP业务验证路径',
  `rollback_cmd` VARCHAR(500) DEFAULT NULL COMMENT '回滚时附加执行的自定义清理命令',
  `canary_enabled` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否启用金丝雀灰度发布: 0-否, 1-是',
  `canary_weight` INT NOT NULL DEFAULT 5 COMMENT '初始金丝雀灰度分流比例(1~50，默认5%)',
  `error_threshold_pct` DOUBLE NOT NULL DEFAULT 10.0 COMMENT '触发自动回滚的灰度报错率红线百分比',
  `min_sample_size` INT NOT NULL DEFAULT 5 COMMENT '触发错误率熔断判定的最小灰度样本请求数',
  `canary_observe_seconds` INT NOT NULL DEFAULT 8 COMMENT '灰度自动流量观测窗口时长(秒)',
  `stable_version` VARCHAR(64) NOT NULL DEFAULT 'v1.0.0' COMMENT '当前线上基线稳定版本号',
  `canary_version` VARCHAR(64) NOT NULL DEFAULT 'v1.1.0' COMMENT '待灰度验证的新版本号',
  `mock_canary_fault_rate` INT NOT NULL DEFAULT 0 COMMENT '保留兼容列(已废弃模拟桩，改用真实HTTP进程状态码)',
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
  `trigger_by` VARCHAR(64) NOT NULL DEFAULT 'MANUAL' COMMENT '触发来源: MANUAL / WEBHOOK:user',
  `git_branch` VARCHAR(64) DEFAULT NULL COMMENT '本次构建检出的Git分支',
  `git_commit_sha` VARCHAR(64) DEFAULT NULL COMMENT '本次构建真实Git Commit短SHA',
  `git_commit_msg` VARCHAR(255) DEFAULT NULL COMMENT '本次构建最新Git提交说明',
  `env_type` VARCHAR(16) NOT NULL DEFAULT 'DEV' COMMENT '本次运行环境快照: DEV / STAGING / PROD',
  `sandbox_mode` VARCHAR(24) NOT NULL DEFAULT 'HOST' COMMENT '本次运行沙箱模式快照',
  `current_step_order` INT NOT NULL DEFAULT 0 COMMENT '当前推进/挂起所在的步骤序号',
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
  `step_order` INT NOT NULL COMMENT '步骤执行顺序',
  `step_name` VARCHAR(64) NOT NULL COMMENT '步骤名称',
  `command` VARCHAR(500) NOT NULL COMMENT '实际执行的业务构建命令',
  `require_approval` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '步前人工审批卡点',
  `sandbox_mode` VARCHAR(24) NOT NULL DEFAULT 'HOST' COMMENT '实际执行隔离模式',
  `docker_image` VARCHAR(128) DEFAULT NULL COMMENT '容器模式下使用的镜像',
  `container_cmd` VARCHAR(1000) DEFAULT NULL COMMENT '受控容器执行命令摘要',
  `status` VARCHAR(32) NOT NULL DEFAULT 'PENDING' COMMENT '步骤状态',
  `exit_code` INT DEFAULT NULL COMMENT '进程退出码',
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
  `gate_type` VARCHAR(24) NOT NULL DEFAULT 'POLICY_GATE' COMMENT '卡点类型',
  `status` VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '审批状态',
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
-- 5. 金丝雀灰度发布单与真实双实例反代指标表 (t_canary_release)
-- ----------------------------
CREATE TABLE `t_canary_release` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '灰度发布单ID',
  `run_id` BIGINT NOT NULL COMMENT '关联 t_pipeline_run.id',
  `project_id` BIGINT NOT NULL COMMENT '关联 t_project.id',
  `stable_version` VARCHAR(64) NOT NULL COMMENT '基线稳定版标识',
  `canary_version` VARCHAR(64) NOT NULL COMMENT '金丝雀新版标识',
  `stable_url` VARCHAR(255) DEFAULT NULL COMMENT '基线实例真实HTTP上游地址',
  `canary_url` VARCHAR(255) DEFAULT NULL COMMENT '金丝雀实例真实HTTP上游地址',
  `stable_pid` BIGINT DEFAULT NULL COMMENT '基线实例真实操作系统PID',
  `canary_pid` BIGINT DEFAULT NULL COMMENT '金丝雀实例真实操作系统PID',
  `initial_weight` INT NOT NULL DEFAULT 5 COMMENT '初始灰度分流百分比(默认5%)',
  `canary_weight` INT NOT NULL DEFAULT 5 COMMENT '当前生效灰度分流百分比',
  `error_threshold_pct` DOUBLE NOT NULL DEFAULT 10.0 COMMENT '报错率自动回滚红线百分比',
  `min_sample_size` INT NOT NULL DEFAULT 5 COMMENT '最小置信样本请求数',
  `status` VARCHAR(24) NOT NULL DEFAULT 'CANARY_RUNNING' COMMENT '灰度状态: CANARY_RUNNING / PROMOTED / ROLLED_BACK',
  `total_requests` BIGINT NOT NULL DEFAULT 0 COMMENT '真实反代转发总请求数',
  `stable_requests` BIGINT NOT NULL DEFAULT 0 COMMENT '转发至基线实例请求数',
  `stable_errors` BIGINT NOT NULL DEFAULT 0 COMMENT '基线实例真实HTTP 5xx/连接错误数',
  `canary_requests` BIGINT NOT NULL DEFAULT 0 COMMENT '转发至金丝雀实例请求数',
  `canary_errors` BIGINT NOT NULL DEFAULT 0 COMMENT '金丝雀实例真实HTTP 5xx/连接错误数',
  `canary_error_rate` DOUBLE NOT NULL DEFAULT 0.0 COMMENT '金丝雀真实错误率百分比',
  `canary_avg_latency_ms` BIGINT NOT NULL DEFAULT 0 COMMENT '金丝雀真实网络往返平均耗时(ms)',
  `rollback_reason` VARCHAR(500) DEFAULT NULL COMMENT '触发自动熔断回滚或人工回滚的原因说明',
  `sample_error_log` VARCHAR(500) DEFAULT NULL COMMENT '真实捕获的上游HTTP 500响应体或网络异常摘要',
  `start_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '灰度启动时间',
  `end_time` DATETIME DEFAULT NULL COMMENT '灰度转正或回滚完成时间',
  `update_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_run_id` (`run_id`),
  KEY `idx_project_status` (`project_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='金丝雀灰度分流与自动回滚审计表';

-- ----------------------------
-- 初始化真实可构建、可双端口进程部署、可七层反代灰度的业务微服务项目
-- ----------------------------
INSERT INTO `t_project` (
  `name`, `description`, `work_dir`, `git_branch`, `webhook_secret`, `steps_config`,
  `env_type`, `require_approval`, `sandbox_mode`, `docker_image`,
  `deploy_enabled`, `artifact_path`, `service_args`,
  `stable_port`, `canary_port`, `stable_url`, `canary_url`,
  `health_check_path`, `canary_probe_path`,
  `canary_enabled`, `canary_weight`, `error_threshold_pct`, `min_sample_size`,
  `canary_observe_seconds`, `stable_version`, `canary_version`
) VALUES (
  'order-pricing-service',
  '订单计费核心微服务（真实编译打包 Jar -> 双端口进程部署 9081/9082 -> 真七层 HTTP 反代 5% 灰度与故障杀进程回滚）',
  'D:/xfg/Harness/demo-order-service',
  'master',
  'harness-prod-secret',
  '[{"name":"单元测试与可执行Jar打包","cmd":"mvn clean package -B","requireApproval":false}]',
  'STAGING',
  0,
  'DOCKER_AUTO',
  'maven:3.9.6-eclipse-temurin-17',
  1,
  'target/demo-order-service.jar',
  '',
  9081,
  9082,
  'http://127.0.0.1:9081',
  'http://127.0.0.1:9082',
  '/health',
  '/api/orders/quote?sku=SKU_101&qty=2',
  1,
  5,
  10.0,
  5,
  8,
  'v1.0.0',
  'v1.1.0'
);
