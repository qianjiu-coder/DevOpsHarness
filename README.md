# MiniHarness · 持续集成、容器沙箱与七层 HTTP 反代灰度发布平台

基于 **JDK 17 + Spring Boot 3.2 (Spring MVC 三层架构) + MyBatis + MySQL 8.0** 从零手写的企业级软件交付与渐进式灰度回滚平台。

全链路 **零假模拟桩**：集成真实 Git 检出与 HMAC Webhook 验签、可插拔责任链发布策略门禁、无阻塞持久化人工审批挂起、受控 Docker Cgroups 容器隔离、**双端口真实业务 JVM 进程拉起监管**，以及基于 `HttpClient` 真实转发 TCP 流量的 **七层 HTTP 反向代理 5% 金丝雀分流与报错超标秒级杀进程回滚**。

---

## 一、 快速启动与全真交付体验

1. **数据库准备**：
   - 全新环境执行 [sql/init.sql](sql/init.sql)；
   - 已有旧版数据库按序执行增量脚本（最终执行 [sql/real_production_upgrade.sql](sql/real_production_upgrade.sql)）。
2. **启动平台**：
   - 运行 [HarnessApplication.java](src/main/java/com/xfg/harness/HarnessApplication.java)，浏览器访问 **`http://localhost:8080`**。
3. **体验真实双进程 5% 灰度发布与故障强杀回滚**：
   - 平台已内置真实独立可编译启动的订单计费微服务 [demo-order-service](demo-order-service/pom.xml)：
     - **正常滚动升级**：直接点击左侧 `order-pricing-service` 的 **「▶ 发布」** —— 平台自动锁定当前 Git Commit SHA $\rightarrow$ 通过 6 道责任链门禁 $\rightarrow$ 执行 `mvn clean package -B` 打出真实可执行 Jar $\rightarrow$ 拉起 `:9081` 基线进程与 `:9082` 金丝雀进程并通过真实 `GET /health` 存活探针校验 $\rightarrow$ 通过七层反代网关 (`/api/proxy/{projectId}/**`) 按 `5%` 比例转发真实 HTTP 计费请求 $\rightarrow$ 验收达标后零停机将 `:9081` 基线滚动升级至新版本并回收临时 `:9082` 进程！
     - **真实 HTTP 500 自动切零与杀进程回滚**：点击项目卡片上的 **`✎`**（或顶部「导入工程配置预设」），在候选进程附加 JVM 参数 `serviceArgs` 中填入 `-Dorder.bug.nullCoupon=true` 后点击「发布」 —— `:9082` 金丝雀进程在接收无优惠券用户的真实 HTTP 请求时抛出 `NullPointerException` 返回真实 `HTTP 500`，而 `95%` 基线 `:9081` 流量全程 `HTTP 200`；当金丝雀命中数达到最小置信样本时，**反代网关微秒级将权重切回 `0%`、真正强杀 `:9082` 故障进程 `PID` 释放端口，并联动 AI 分析捕获的真实 HTTP 500 响应体生成事故复盘报告**！

---

## 二、 核心工程架构与面试深挖亮点

### 1. 真七层 HTTP 反向代理灰度网关 + 双进程零停机/杀进程监管 (`Step 3 & Step 4`)
- **真实七层反向代理 (`HttpReverseProxyClient` + `CanaryReverseProxyController`)**：
  - 暴露 `ANY /api/proxy/{projectId}/**` 透明反代网关，过滤 RFC 7230 逐跳头后通过 JDK 17 `HttpClient` 真实转发请求至 `stableUrl` (`:9081`) 或 `canaryUrl` (`:9082`)，严格区分客户端 `4xx` 与服务端故障（`HTTP 500~599`、连接拒绝 `502`、响应超时 `504`）。
- **`CRC32` 100 桶一致性哈希粘性路由 + `LongAdder` 无锁指标 (`CanaryTrafficRouter` + `ActiveCanarySlot`)**：
  - 同一用户 `userId` 恒定命中同一分桶且在 `5% -> 25% -> 50% -> 100%` 扩量时单调保留不回退；支持 `X-Canary-Tag: always` 内部染色验收，并在回滚切 `0%` 后强制隔离一切流量回基线。
- **Windows Jar 文件锁隔离与进程生命周期监管 (`ServiceInstanceManager`)**：
  - 启动进程前将构建产物归档拷贝至 `.harness-artifacts/` 独立运行副本，彻底解决 Windows 下运行中 JVM 锁死 `target/*.jar` 导致下次 `mvn clean` 报错的经典工程痛点；
  - 报错超标时遵循 **“先内存切零止血、再 `ProcessHandle` 递归强杀故障进程树、后 CAS 落盘审计”** 准则；全量转正时采用 **“100% 流量由 `:9082` 承接 $\rightarrow$ 滚动升级 `:9081` 并等待 `/health` 200 UP $\rightarrow$ 优雅回收 `:9082`”** 实现真零停机滚动升级。

### 2. 真 Git 代码检出溯源与恒定时间验签 Webhook (`Step 2`)
- **安全 Git 工作区同步 (`GitWorkspaceManager`)**：自动识别首次 `git clone --single-branch` 与增量 `git fetch / pull --ff-only`，禁用终端交互弹窗、脱敏日志内嵌 Token、拦截 `-` 前缀参数注入（防 `--upload-pack` 注入），并在每次运行记录真实 `branch` 与 7 位 `commit_sha`。
- **多平台 Webhook 验签触发 (`WebhookSignatureVerifier` + `WebhookController`)**：兼容 GitHub `X-Hub-Signature-256` (`HMAC-SHA256`) 与 GitLab `X-Gitlab-Token`，采用 `MessageDigest.isEqual` 恒定时间比对防计时侧信道攻击，并自动过滤非监控分支推送。

### 3. 责任链发布策略门禁 + 无阻塞人工审批 + Docker 容器隔离 (`Week 2`)
- **6 道可插拔责任链门禁 (`ReleasePolicyChainEngine`)**：高危命令红线短路阻断 $\rightarrow$ 容器配额与防目录挂载逃逸预检 $\rightarrow$ 灰度比例与 SLO 阈值预检 $\rightarrow$ Git 工作区洁净度校验 $\rightarrow$ 变更时间窗封网校验 $\rightarrow$ 生产审批自动升级。
- **零线程阻塞审批挂起 (`PipelineApprovalMapper`)**：进入 `WAITING_APPROVAL` 时持久化步骤断点并立即归还线程池与 SSE 连接（跨服务重启不丢失）；批准时经双重 SQL `CAS` + `afterCommit` 事务提交后钩子唤醒断点续跑。
- **Docker Cgroups 容器沙箱 (`DockerCommandBuilder`)**：注入 `--cpus`、`--memory`、`--pids-limit`、`no-new-privileges`，拦截 `docker.sock` 与系统目录挂载逃逸，超时主动 `docker rm -f` 销毁后台孤儿容器。

### 4. 异步有界线程池 + 防死锁进程管理 + 冷热双路 SSE + AI 排障 (`Week 1`)
- 自定义有界队列线程池异步调度、`CommandRunner` 独立守护线程抽干输出流防死锁、`SseLogBroadcaster` 内存缓冲补齐晚订阅日志 + 历史落库回放、`AiDiagnosisServiceImpl` 融合末尾报错/真实上游 5xx 响应与 `git diff` 输出诊断方案。
