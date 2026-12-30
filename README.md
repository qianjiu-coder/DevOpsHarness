# MiniHarness · 轻量级 AI 辅助软件交付与排障平台 (Week 1 完整闭环版)

基于 **JDK 17 + Spring Boot 3.2 (Spring MVC 三层架构) + MyBatis + 本机 MySQL 8.0** 从零手写的持续集成与智能排障 MVP 底座。

---

## 一、 快速启动与体验（打开浏览器即可操作）

1. **初始化数据库**：在本机 MySQL 中运行 [sql/init.sql](sql/init.sql)（已执行过无需重复执行）。
2. **检查配置**：确认 `src/main/resources/application.yml` 中的 MySQL 账号密码（如需对接真实 DeepSeek / 通义千问大模型，可将 `harness.ai.mock-enabled` 设为 `false` 并填入 `api-key`）。
3. **启动并打开可视化控制台**：
   - 运行 `com.xfg.harness.HarnessApplication`；
   - 浏览器直接访问：**`http://localhost:8080`**
   - 点击左侧项目的 **`▶ 构建`** 查看绿色正常编译流水线，或点击右上角 **`🧪 一键演练【JUnit 除零 Bug + AI 诊断】`** 亲眼观看红字单测报错拦截、后续步骤自动 `SKIPPED` 以及底部自动弹出 **🤖 AI 智能排障卡片**！

---

## 二、 Week 1 核心工程亮点汇总（可直接用于简历与面试拆解）

1. **异步流水线与线程池隔离 (`ThreadPoolConfig` + `PipelineAsyncExecutor`)**
   - 采用自定义有界阻塞队列线程池处理耗时构建任务，触发接口毫秒级落库 `PENDING` 返回 `runId`；
   - 将 `@Async` 抽离至独立 Bean 跨代理调用，规避 Spring AOP 同类自调用异步失效陷阱。
2. **防死锁、防僵尸进程的子进程沙箱执行器 (`CommandRunner`)**
   - 通过 `redirectErrorStream(true)` 合并输出/错误流并配合独立守护线程实时抽干管道，彻底杜绝子进程管道缓冲区死锁；
   - 支持超时控制，超时后通过 JDK 17 `ProcessHandle.descendants()` 递归强杀整个子孙进程树。
3. **冷热双路 SSE 实时日志直播 (`SseLogBroadcaster`)**
   - 基于 Spring MVC 原生 `SseEmitter` 实现构建控制台逐行直播；
   - 设计运行期内存缓冲解决前端晚订阅丢行竞态，历史已结束任务自动回退至 MySQL 步骤日志回放，并在 `finally` 中强制回收资源防 OOM。
4. **上下文增强 AI 故障诊断与优雅降级 (`AiDiagnosisServiceImpl`)**
   - 构建 Fail-Fast 失败后自动提取末尾 60 行错误堆栈与工作区 `git diff` 限长代码改动，基于 JDK 17 `HttpClient` 调用大模型生成中文排障报告；
   - 内置超时隔离与本地规则引擎自动降级，确保外部 AI 服务抖动绝不影响核心构建主链路。
5. **服务重启僵死任务自愈补偿 (`PipelineStartupRecoveryRunner`)**
   - 基于 `ApplicationRunner` 在启动阶段自动扫描并收敛因上次异常停机残留的 `PENDING / RUNNING` 僵死记录，保障状态机最终一致性。
