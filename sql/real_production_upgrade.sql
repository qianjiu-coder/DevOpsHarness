-- =====================================================================
-- MiniHarness · 去演练化全真生产级改造增量脚本 (Real Git + 真双进程部署 + 真HTTP反代网关)
-- =====================================================================

SET NAMES utf8mb4;
USE `mini_harness`;

-- 1. 为项目表 t_project 扩展真实 Git 仓库、Webhook 验签及双实例进程部署与 HTTP 反代配置
ALTER TABLE `t_project`
  ADD COLUMN `git_repo_url` VARCHAR(255) DEFAULT NULL COMMENT 'Git仓库克隆地址(为空则直接使用本地workDir仓库)' AFTER `work_dir`,
  ADD COLUMN `git_branch` VARCHAR(64) NOT NULL DEFAULT 'master' COMMENT '目标Git分支' AFTER `git_repo_url`,
  ADD COLUMN `webhook_secret` VARCHAR(128) DEFAULT NULL COMMENT 'Git Webhook验签密钥(支持HMAC-SHA256与Token)' AFTER `git_branch`,
  ADD COLUMN `deploy_enabled` TINYINT(1) NOT NULL DEFAULT 0 COMMENT '构建成功后是否拉起真实服务进程: 0-仅构建, 1-真进程部署' AFTER `docker_network`,
  ADD COLUMN `artifact_path` VARCHAR(255) DEFAULT 'target/demo-order-service.jar' COMMENT '构建产物Jar相对路径' AFTER `deploy_enabled`,
  ADD COLUMN `service_args` VARCHAR(255) DEFAULT NULL COMMENT '目标服务进程附加启动参数(如JVM参数)' AFTER `artifact_path`,
  ADD COLUMN `stable_port` INT NOT NULL DEFAULT 9081 COMMENT '稳定基线实例监听端口' AFTER `service_args`,
  ADD COLUMN `canary_port` INT NOT NULL DEFAULT 9082 COMMENT '金丝雀新实例监听端口' AFTER `stable_port`,
  ADD COLUMN `stable_url` VARCHAR(255) NOT NULL DEFAULT 'http://127.0.0.1:9081' COMMENT '基线实例真实HTTP反代上游地址' AFTER `canary_port`,
  ADD COLUMN `canary_url` VARCHAR(255) NOT NULL DEFAULT 'http://127.0.0.1:9082' COMMENT '金丝雀实例真实HTTP反代上游地址' AFTER `stable_url`,
  ADD COLUMN `health_check_path` VARCHAR(128) NOT NULL DEFAULT '/health' COMMENT '实例真实HTTP健康检查路径' AFTER `canary_url`,
  ADD COLUMN `canary_probe_path` VARCHAR(255) NOT NULL DEFAULT '/api/orders/quote?sku=SKU_101&qty=2' COMMENT '灰度期真实HTTP业务验证路径' AFTER `health_check_path`,
  ADD COLUMN `rollback_cmd` VARCHAR(500) DEFAULT NULL COMMENT '回滚时附加执行的自定义清理命令' AFTER `canary_probe_path`;

-- 2. 为运行主表 t_pipeline_run 增加真实 Git 分支与 Commit SHA 版本溯源字段
ALTER TABLE `t_pipeline_run`
  ADD COLUMN `git_branch` VARCHAR(64) DEFAULT NULL COMMENT '本次构建检出的Git分支' AFTER `trigger_by`,
  ADD COLUMN `git_commit_sha` VARCHAR(64) DEFAULT NULL COMMENT '本次构建真实Git Commit短SHA' AFTER `git_branch`,
  ADD COLUMN `git_commit_msg` VARCHAR(255) DEFAULT NULL COMMENT '本次构建最新Git提交说明' AFTER `git_commit_sha`;

-- 3. 为灰度发布表 t_canary_release 增加真实上游地址与操作系统进程 PID 审计字段
ALTER TABLE `t_canary_release`
  ADD COLUMN `stable_url` VARCHAR(255) DEFAULT NULL COMMENT '基线实例真实HTTP上游地址' AFTER `canary_version`,
  ADD COLUMN `canary_url` VARCHAR(255) DEFAULT NULL COMMENT '金丝雀实例真实HTTP上游地址' AFTER `stable_url`,
  ADD COLUMN `stable_pid` BIGINT DEFAULT NULL COMMENT '基线实例真实操作系统PID' AFTER `canary_url`,
  ADD COLUMN `canary_pid` BIGINT DEFAULT NULL COMMENT '金丝雀实例真实操作系统PID(回滚时强杀下线)' AFTER `stable_pid`;

-- 4. 清理旧演练玩具项目数据，初始化真实可独立构建部署的订单计费微服务项目
DELETE FROM `t_project` WHERE `name` LIKE '%drill%';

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
) ON DUPLICATE KEY UPDATE
  `work_dir` = VALUES(`work_dir`),
  `deploy_enabled` = VALUES(`deploy_enabled`),
  `canary_enabled` = VALUES(`canary_enabled`);
