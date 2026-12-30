# MiniHarness · 轻量级 AI 辅助软件交付、策略门禁与沙箱隔离平台 (Week 1 + Week 2 完整版)

基于 **JDK 17 + Spring Boot 3.2 (Spring MVC 三层架构) + MyBatis + 本机 MySQL 8.0** 从零手写的持续集成、发布风控治理、无阻塞人工审批与容器沙箱排障底座。

---

## 一、 快速启动与一键演练（打开浏览器即可完整体验）

1. **数据库准备**：
   - 全新环境运行 [sql/init.sql](sql/init.sql)；
   - 若已有 Week 1 数据库，执行增量升级脚本 [sql/week2_upgrade.sql](sql/week2_upgrade.sql) 即可无损升级。
2. **启动并打开可视化控制台**：
   - 运行 [HarnessApplication.java](src/main/java/com/xfg/harness/HarnessApplication.java)；
   - 浏览器直接访问：**`http://localhost:8080`**
3. **控制台顶部三大招牌一键演练**：
   - **🛡️ 演练 1【责任链高危门禁拦截】**：触发包含 `rm -rf /` 的违规流水线，观看 Stage 0 责任链第 1 站一票否决短路 `BLOCKED`（零子进程拉起）+ AI 安全整改报告；
   - **⏸️ 演练 2【PROD 审批挂起 + Docker 隔离】**：触发 `PROD` 容器化发布，观看责任链自动将门禁升级为 `WAITING_APPROVAL` 无阻塞挂起（工作线程立即释放归还线程池），在页面审批工作台点击 **「✅ 批准放行并断点续跑」** 后经双重 CAS 唤醒，按受控 Docker Cgroups 规约从挂起断点续跑至 `SUCCESS`；
   - **🧪 演练 3【除零 Bug + AI 排障】**：触发真实 JUnit 单测算术异常拦截、后续步骤自动 `SKIPPED` 以及融合 `git diff` 的 AI 智能排障卡片！

---

## 二、 Week 2 核心架构升级与面试亮点拆解

1. **可插拔责任链发布策略门禁 (`ReleasePolicyChainEngine` + `ReleasePolicyHandler`)**
   - 参考 Servlet `FilterChain` / Netty `ChannelPipeline` 设计索引推进式 `PolicyChain.proceed(context)`，利用 Spring 自动按 `getOrder()` 编排 **5 道治理门禁**：
     `10:高危命令安全红线` $\rightarrow$ `20:容器沙箱与挂载防逃逸预检` $\rightarrow$ `30:Git工作区洁净度校验` $\rightarrow$ `40:发布变更时间窗与封网校验` $\rightarrow$ `50:生产与高危变更审批门禁`。
   - 支持 **硬阻断短路（`BLOCK`，前置命中后立即截断后续节点）** 与 **风险升级汇合（`REQUIRE_APPROVAL`）**，逐节点耗时与判词 JSON 持久化落盘并在前端可视化展示。
2. **无阻塞人工审批挂起与双重 CAS 断点续跑 (`PipelineApprovalMapper` + `ApprovalTimeoutScheduler`)**
   - **拒绝线程池假死**：同时支持 **Stage 0 策略门禁审批 (`POLICY_GATE`)** 与 **步骤级精准卡点 (`STEP_GATE`)**。触发挂起时仅持久化 `current_step_order` 检查点与 `t_pipeline_approval` 单据，主动下发 SSE `paused` 事件关闭闲置长连接，**异步工作线程立即 `return` 归还 `pipelineExecutor` 线程池**（即使挂起数小时甚至重启 Spring Boot 服务，挂起单据依旧完好保留可随时续跑）。
   - **防并发重入与事务竞态**：审批接口采用 **`t_pipeline_approval` + `t_pipeline_run` 双重乐观条件 CAS 更新**，配合 `TransactionSynchronizationManager.afterCommit` 确保事务提交可见后再异步投递 `resumePipelineAsync` 从断点步骤恢复执行；内置 `@Scheduled` 定时巡检自动超时收敛逾期未批单据。
3. **策略模式 Docker 容器沙箱隔离执行器 (`SandboxExecutionRouter` + `DockerCommandBuilder`)**
   - 支持 `HOST` / `DOCKER_AUTO` / `DOCKER` 三态隔离：通过白名单正则与 `ProcessBuilder(List<String>)` 直传参数列表杜绝 Shell 注入，显式附加 `--rm`、`--cpus`、`--memory`、`--pids-limit`、`--network=bridge|none` 与 `--security-opt=no-new-privileges`，并严格拦截磁盘根目录、系统目录及 `docker.sock` 挂载逃逸。
   - **防孤儿容器逃逸**：步骤超时时不仅终止宿主机 CLI 进程树，更在超时钩子中主动执行 `docker rm -f <containerName>` 强杀后台 Daemon 容器；同时支持 `DOCKER_AUTO` 探针感知降级，在未安装 Docker Desktop 的本地开发机也能编译输出等价容器规约并平滑验证全链路。

---

## 三、 Week 1 核心工程底座亮点汇总

1. **异步流水线与线程池隔离 (`ThreadPoolConfig` + `PipelineAsyncExecutor`)**：自定义有界阻塞队列线程池 + 独立 Bean 跨代理 `@Async` 调用。
2. **防死锁、防僵尸进程的子进程执行器 (`CommandRunner`)**：合并输出流 + 独立守护线程抽干管道 + JDK 17 `ProcessHandle.descendants()` 递归强杀子孙进程树。
3. **冷热双路 SSE 实时日志直播 (`SseLogBroadcaster`)**：内存缓冲补齐晚订阅日志 + 历史构建自动回退 MySQL 日志回放。
4. **上下文增强 AI 故障诊断与优雅降级 (`AiDiagnosisServiceImpl`)**：融合末尾 60 行报错、门禁拦截规则、容器 `OOMKilled (exitCode=137)` 特征与最近 `git diff`，无 Key 自动降级本地规则引擎。
5. **服务重启僵死任务自愈补偿 (`PipelineStartupRecoveryRunner`)**：启动时精准收敛异常中断的 `PENDING / RUNNING` 僵死记录，同时智能保护 `WAITING_APPROVAL` 人工挂起单据。
