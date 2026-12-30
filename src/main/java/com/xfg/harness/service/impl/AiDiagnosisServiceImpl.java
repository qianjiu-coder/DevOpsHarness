package com.xfg.harness.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xfg.harness.entity.PipelineStep;
import com.xfg.harness.entity.Project;
import com.xfg.harness.service.AiDiagnosisService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * AI 构建故障与安全门禁智能诊断实现类 (Week 2 增强：新增策略门禁拦截、容器沙箱逃逸、OOMKilled 137 识别)
 */
@Service
public class AiDiagnosisServiceImpl implements AiDiagnosisService {

    private static final Logger log = LoggerFactory.getLogger(AiDiagnosisServiceImpl.class);

    private static final int MAX_GIT_DIFF_CHARS = 3000;

    @Value("${harness.ai.mock-enabled:true}")
    private boolean mockEnabled;

    @Value("${harness.ai.base-url:https://api.deepseek.com/v1/chat/completions}")
    private String baseUrl;

    @Value("${harness.ai.api-key:}")
    private String apiKey;

    @Value("${harness.ai.model:deepseek-chat}")
    private String model;

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public AiDiagnosisServiceImpl(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    @Override
    public String diagnoseFailure(Project project, PipelineStep failedStep, String errorSummary, File workDir) {
        String stepDesc = failedStep != null
                ? String.format("步骤 #%d [%s] (隔离模式: %s, 命令: %s, exitCode=%s)",
                failedStep.getStepOrder(), failedStep.getStepName(),
                failedStep.getSandboxMode(), failedStep.getCommand(), failedStep.getExitCode())
                : "Stage 0 责任链发布策略门禁 / 初始化预检阶段";

        String gitDiff = collectRecentGitDiff(workDir);

        if (mockEnabled || apiKey == null || apiKey.isBlank()) {
            log.info("[AI诊断] 当前为本地模拟诊断模式 (mockEnabled={}, apiKeyConfigured={})",
                    mockEnabled, apiKey != null && !apiKey.isBlank());
            return buildLocalSmartDiagnosis(project.getName(), stepDesc, errorSummary, gitDiff, null);
        }

        try {
            return callOpenAiCompatibleApi(project.getName(), stepDesc, errorSummary, gitDiff);
        } catch (Exception e) {
            log.warn("[AI诊断] 调用外部大模型接口失败，自动触发优雅降级: {}", e.getMessage());
            return buildLocalSmartDiagnosis(project.getName(), stepDesc, errorSummary, gitDiff, e.getMessage());
        }
    }

    private String callOpenAiCompatibleApi(String projectName,
                                           String stepDesc,
                                           String errorSummary,
                                           String gitDiff) throws Exception {
        String systemPrompt = "你是一位资深的 Java、容器沙箱与 DevOps 持续交付治理专家。"
                + "请根据提供的【失败/阻断阶段】、【报错或门禁拦截摘要】以及【最近 Git 代码改动】，"
                + "用简洁清晰的中文输出 3 点：\n"
                + "1. 【故障/拦截根因】：一句话精准指出导致构建失败、容器异常或门禁拦截的直接原因；\n"
                + "2. 【问题定位】：指出具体触发规则、报错文件行号或违规配置项；\n"
                + "3. 【修复建议】：给出可直接复制执行的修复代码、容器配额调整或合规整改方案。";

        String userPrompt = String.format(
                "项目名称：%s\n失败位置：%s\n\n=== 报错或门禁审计摘要 ===\n%s\n\n=== 最近 Git 代码变更 ===\n%s",
                projectName, stepDesc,
                errorSummary != null ? errorSummary : "(无日志)",
                gitDiff);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("temperature", 0.2);
        body.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt)
        ));

        String requestJson = objectMapper.writeValueAsString(body);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl.trim()))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey.trim())
                .POST(HttpRequest.BodyPublishers.ofString(requestJson, StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("HTTP 状态码 " + response.statusCode() + ": " + response.body());
        }

        JsonNode root = objectMapper.readTree(response.body());
        JsonNode contentNode = root.path("choices").path(0).path("message").path("content");
        if (contentNode.isMissingNode() || contentNode.asText().isBlank()) {
            throw new IllegalStateException("大模型返回内容为空");
        }
        return contentNode.asText().trim();
    }

    private String collectRecentGitDiff(File workDir) {
        if (workDir == null || !workDir.exists() || !workDir.isDirectory()) {
            return "(工作目录不存在，无法采集 Git 变更)";
        }
        String uncommitted = runQuickGitCommand(workDir, List.of("git", "diff", "HEAD"));
        if (uncommitted != null && !uncommitted.isBlank()) {
            return truncate(uncommitted, MAX_GIT_DIFF_CHARS);
        }
        String lastCommit = runQuickGitCommand(workDir, List.of("git", "log", "-1", "-p", "--stat"));
        if (lastCommit != null && !lastCommit.isBlank()) {
            return truncate(lastCommit, MAX_GIT_DIFF_CHARS);
        }
        return "(当前目录未检测到 Git 变更记录，仅依据日志摘要诊断)";
    }

    private String runQuickGitCommand(File workDir, List<String> cmd) {
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.directory(workDir);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            StringBuilder sb = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append("\n");
                    if (sb.length() > MAX_GIT_DIFF_CHARS + 500) {
                        break;
                    }
                }
            }
            boolean done = p.waitFor(5, TimeUnit.SECONDS);
            if (!done) {
                p.destroyForcibly();
                return null;
            }
            return p.exitValue() == 0 ? sb.toString().trim() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private String buildLocalSmartDiagnosis(String projectName,
                                            String stepDesc,
                                            String errorSummary,
                                            String gitDiff,
                                            String fallbackReason) {
        String err = errorSummary != null ? errorSummary : "";
        String rootCause;
        String locationHint;
        String fixAdvice;

        if (err.contains("高危命令安全红线") || err.contains("高危安全红线")) {
            rootCause = "流水线在 Stage 0 被【责任链高危命令红线门禁 (CommandBlacklistPolicyHandler)】一票否决短路阻断，未启动任何子进程或容器。";
            locationHint = err;
            fixAdvice = "立即从项目 `stepsConfig` 中移除 `rm -rf /`、`DROP DATABASE`、`mkfs`、`shutdown` 等破坏性指令；若需清理构建目录，请改为 `mvn clean` 或限定在项目相对子目录如 `rm -rf ./target`。";
        } else if (err.contains("严格容器隔离") || err.contains("Docker Daemon 未就绪") || err.contains("Docker Engine 不可用")) {
            rootCause = "项目强制要求严格 Docker 容器沙箱隔离 (`sandboxMode=DOCKER`)，但当前宿主机未运行 Docker Daemon，门禁已阻断裸跑以防环境污染。";
            locationHint = err;
            fixAdvice = "方案 1：在本机安装并启动 Docker Desktop 后重试；方案 2：在无 Docker 的本地开发机调试时，将项目沙箱模式调整为 `DOCKER_AUTO`（自动生成容器编排规约并降级至受限工作区执行）。";
        } else if (err.contains("容器沙箱安全违规")) {
            rootCause = "容器沙箱预检门禁检测到高危宿主机目录挂载逃逸风险（如尝试挂载磁盘根目录、`C:/Windows`、`/etc` 或 `docker.sock`）。";
            locationHint = err;
            fixAdvice = "请将项目 `workDir` 指向独立的业务工程子目录（例如 `D:/xfg/Harness`），严禁挂载系统根目录或宿主机 Docker Socket。";
        } else if (err.contains("封网禁发期")) {
            rootCause = "当前命中【发布变更时间窗门禁 (ChangeWindowPolicyHandler)】全局封网窗口 (`freeze-window-active=true`)，禁止 `PROD` 生产发布。";
            locationHint = err;
            fixAdvice = "如属非紧急需求请待封网结束后发布；如属线上 P0 紧急止血修复，请联系平台管理员在 `application.yml` 临时解除封网开关并走人工审批通道。";
        } else if (err.contains("exitCode=137") || err.contains("OOMKilled")) {
            rootCause = "Docker 隔离容器触发内存超限 (exitCode=137 / Linux Cgroup OOMKilled)，构建进程因超出 `--memory` 硬配额被内核强制杀死。";
            locationHint = "触发位置：" + stepDesc;
            fixAdvice = "调大项目的 `dockerMemLimit`（例如从 `512m` 提升至 `1g` 或 `2g`），或在 Maven 构建命令中限制 JVM 堆大小 `MAVEN_OPTS=\"-Xmx384m\"`。";
        } else if (err.contains("/ by zero") || err.contains("ArithmeticException")) {
            rootCause = "单元测试或运行期触发了算术除零异常 (java.lang.ArithmeticException: / by zero)。";
            locationHint = "请查看上方报错堆栈中指向的测试类或业务类具体行号。";
            fixAdvice = "在除法运算前增加除数非零校验（如 `if (divisor == 0) throw new IllegalArgumentException(...)`），或修正测试用例中的模拟入参。";
        } else if (err.contains("COMPILATION ERROR") || err.contains("编译错误") || err.contains("cannot find symbol")) {
            rootCause = "Maven Java 源码编译阶段失败 (COMPILATION ERROR)，存在语法错误、缺少分号或找不到类/方法符号。";
            locationHint = "请重点核查日志中 `[ERROR] /.../xxx.java:[行号,列号]` 标记的源码位置。";
            fixAdvice = "对照报错行修正拼写或导包（import），在本地执行 `mvn test-compile` 验证通过后再重新触发流水线。";
        } else if (err.contains("不是内部或外部命令") || err.contains("command not found")) {
            rootCause = "构建步骤中配置的可执行命令拼写错误，或未在当前宿主机/容器基础镜像中安装。";
            locationHint = "触发位置：" + stepDesc;
            fixAdvice = "检查项目的 `stepsConfig` 命令名称拼写，或在容器隔离模式下更换包含对应工具链的 `dockerImage`（如 `maven:3.9.6-eclipse-temurin-17`）。";
        } else if (err.contains("HARNESS_TIMEOUT")) {
            rootCause = "构建步骤执行超过平台最大安全时限，已被守护线程强制终止进程树及关联沙箱容器 (`docker rm -f`)。";
            locationHint = "触发位置：" + stepDesc;
            fixAdvice = "排查命令是否存在阻塞等待用户输入、死循环或网络拉取卡死；若容器配置了 `--network=none` 导致无法下载依赖，请切换为 `bridge` 或挂载本地 `.m2` 缓存。";
        } else if (err.contains("工作目录不存在")) {
            rootCause = "项目配置的工作目录 (workDir) 路径无效或已被移动删除。";
            locationHint = err;
            fixAdvice = "请调用 `PUT /api/projects/{id}` 将 `workDir` 修改为本机真实存在的项目文件夹路径。";
        } else {
            rootCause = "构建子进程或容器返回了非零退出码，步骤执行未通过。";
            locationHint = "失败位置：" + stepDesc;
            fixAdvice = "请结合控制台末尾最后 10 行错误输出排查测试断言、依赖配置或环境变量。";
        }

        String header = fallbackReason == null
                ? "【智能排障与治理报告（本地规则模拟模式 —— 在 application.yml 配置 API Key 并设 mock-enabled: false 可切换真实大模型）】"
                : "【智能排障与治理报告（外部大模型调用降级: " + fallbackReason + "）】";

        boolean hasGitContext = gitDiff != null && !gitDiff.startsWith("(");
        return String.format("%s\n"
                        + "1. 【故障/拦截根因】：%s\n"
                        + "2. 【问题定位】：%s（项目：%s，已采集 Git 变更上下文：%s）\n"
                        + "3. 【修复建议】：%s",
                header, rootCause, locationHint, projectName,
                hasGitContext ? "是" : "无未提交 Git 差异",
                fixAdvice);
    }

    private String truncate(String text, int maxLen) {
        if (text == null || text.length() <= maxLen) {
            return text;
        }
        return text.substring(0, maxLen) + "\n... [Git Diff 已截断，省略剩余 " + (text.length() - maxLen) + " 字符]";
    }
}
