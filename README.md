# MiniHarness · 轻量级 AI 辅助软件交付、策略门禁与金丝雀自动回滚平台 (Week 1 ~ Week 3 全闭环版)

基于 **JDK 17 + Spring Boot 3.2 (Spring MVC 三层架构) + MyBatis + 本机 MySQL 8.0** 从零手写的持续集成、责任链发布治理、无阻塞人工审批、容器沙箱隔离与 **5% 金丝雀报错超标自动回滚** 平台。

---

## 一、 快速启动与五大一键演练（打开浏览器即可完整体验）

1. **数据库准备**：
   - 全新初始化运行 [sql/init.sql](sql/init.sql)；
   - 已有旧库按需执行增量脚本 [sql/week2_upgrade.sql](sql/week2_upgrade.sql) 与 [sql/week3_upgrade.sql](sql/week3_upgrade.sql)。
2. **启动可视化控制台**：
   - 运行 [HarnessApplication.java](src/main/java/com/xfg/harness/HarnessApplication.java)；
   - 浏览器访问：**`http://localhost:8080`**
3. **控制台顶部 5 大一键演练（覆盖 3 周完整能力闭环）**：
   - **🚨 演练 1【5% 灰度报错超标自动回滚】(Week 3)**：构建通过后自动切入 `5%` 金丝雀灰度分流（`95%` 基线流量全程 `0` 报错无感保护），金丝雀新版触发优惠券空指针 `500` 异常突破 `10%` 红线后，**毫秒级自动切零回滚 (`ROLLED_BACK`) + 20 次止血回归拨测 + AI 灰度事故复盘报告**！
   - **🐤 演练 2【5% 灰度健康全量转正】(Week 3)**：`5%` 金丝雀观测期 `0` 报错通过 SLO 守护，自动按一致性哈希分桶单调阶梯扩量 `5% -> 50% -> 100%` 晋升为新基线版本 (`PROMOTED`)！
   - **⏸️ 演练 3【PROD 审批挂起 + Docker 隔离】(Week 2)**：触发 `PROD` 容器化发布，观察无阻塞挂起 `WAITING_APPROVAL`（工作线程立即释放），批准后经双重 CAS 唤醒并在受控 Docker 沙箱断点续跑。
   - **🛡️ 演练 4【责任链高危门禁拦截】(Week 2)**：包含 `rm -rf /` 的违规流水线在 Stage 0 被第 1 站红线门禁一票否决短路 `BLOCKED`。
   - **🧪 演练 5【除零 Bug + AI 排障】(Week 1)**：真实 JUnit 单测算术异常 Fail-Fast 拦截 + 融合 `git diff` 的 AI 智能排障。

---

## 二、 三周核心工程亮点拆解（可直接用于简历与面试深挖）

### 第 3 周：5% 金丝雀灰度分流 + 报错超标毫秒级自动回滚
1. **三层优先级一致性哈希粘性路由器 (`CanaryTrafficRouter`)**
   - 摒弃会导致同一用户版本横跳闪烁的 `Math.random()`，基于硬件加速 **`CRC32` 100 桶确定性哈希** 实现用户级粘性分流（`bucket < 5` 命中 `CANARY`，`5..99` 命中 `STABLE`）；
   - 支持 **单调分桶扩量**（`5% -> 25% -> 50% -> 100%` 扩量时已进灰度的用户不回退旧版）、**Header 染色强路由 (`X-Canary-Tag: always`)** 以及 **匿名流量 `AtomicLong` 平滑轮询兜底**。
2. **无锁高并发指标观测与防冷启动误杀保护 (`ActiveCanarySlot`)**
   - 网关转发热路径采用 JDK `LongAdder` 分段无锁统计总流量、基线/金丝雀命中数、5xx 错误率与平均延迟；
   - 引入 **最小置信样本保护阈值 (`minSampleSize`)**，彻底解决刚切流第 1 单偶发报错即被判定 `100% 错误率` 的冷启动误回滚痛点。
3. **“先止血、后审计”毫秒级熔断切零回滚 (`CanaryReleaseServiceImpl`)**
   - 一旦金丝雀错误率突破 `errorThresholdPct` 红线：① 第一时间将内存路由权重 `AtomicInteger` 原子清零 (`5% -> 0%`)，毫秒级摘除故障实例（此时即便带染色头也强制切回基线版）；② 通过 MySQL `CAS` 幂等收敛终态并自动发起切流后止血拨测；③ 自动触发 AI 生成包含**爆炸半径评估**的灰度回滚复盘报告；
   - **重启 Fail-Safe 兜底**：若控制面在 `CANARY_RUNNING` 期间异常重启，启动自愈器自动将未完结灰度单切零回滚，绝不让无人看守的灰度版本悬空在线上。

### 第 2 周：责任链发布策略门禁 + 无阻塞人工审批挂起 + Docker 容器隔离
1. **可插拔责任链门禁 (`ReleasePolicyChainEngine`)**：按 `Order` 自动编排 6 道治理关卡（高危命令红线、容器挂载预检、灰度配额与 SLO 预检、Git 工作区合规、变更时间窗封网、生产审批升级），支持硬阻断短路与风险升级。
2. **无阻塞持久化审批挂起 (`PipelineApprovalMapper`)**：进入 `WAITING_APPROVAL` 时持久化 `current_step_order` 断点并立即归还工作线程与 SSE 长连接；批准时经双重 CAS + `afterCommit` 钩子唤醒断点续跑，内置 `@Scheduled` 超时自动关闭。
3. **Docker 容器沙箱隔离 (`DockerCommandBuilder` + `SandboxExecutionRouter`)**：白名单参数直传防注入，附加 `--cpus` / `--memory` / `--pids-limit` / `no-new-privileges`，拦截根目录与 `docker.sock` 挂载逃逸，超时主动 `docker rm -f` 强杀后台孤儿容器，并支持 `DOCKER_AUTO` 无 Docker 开发机自适应降级。

### 第 1 周：异步构建调度 + 防死锁进程管理 + 冷热双路 SSE + AI 排障
1. **有界线程池异步编排 (`ThreadPoolConfig` + `PipelineAsyncExecutor`)** 与独立 Bean 跨代理 `@Async`。
2. **防死锁、防僵尸子进程执行器 (`CommandRunner`)**：合并输出流 + 独立守护线程抽干管道 + `ProcessHandle.descendants()` 递归强杀进程树。
3. **冷热双路 SSE 实时日志流 (`SseLogBroadcaster`)** 与 **融合 `git diff` 的 AI 智能排障 (`AiDiagnosisServiceImpl`)**。
