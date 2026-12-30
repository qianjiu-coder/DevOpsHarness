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
 * AI 构建故障智能诊断实现类 (Day 5 核心实现)
 *
 * 工程亮点：
 * 1. 上下文增强：不仅发送报错日志摘要，还自动采集工作区最近的 Git Diff 代码变更并截断限长（防止撑爆 Token 预算）；
 * 2. 零第三方 SDK 依赖：基于 JDK 17 标准 HttpClient 对接任意兼容 OpenAI 协议的大模型 (DeepSeek / 通义千问 / Kimi / GPT)；
 * 3. 非核心链路优雅降级：未配 API Key 或外部大模型超时异常时，自动回退至本地规则引擎诊断，绝不拖垮主构建线程池。
 */
@Service
public class AiDiagnosisServiceImpl implements AiDiagnosisService {

    private static final Logger log = LoggerFactory.getLogger(AiDiagnosisServiceImpl.class);

    /** Git Diff 最大截取字符数，控制单次 Prompt Token 成本 */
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
                ? String.format("步骤 #%d [%s] (命令: %s, exitCode=%s)",
                failedStep.getStepOrder(), failedStep.getStepName(),
                failedStep.getCommand(), failedStep.getExitCode())
                : "流水线初始化校验阶段";

        String gitDiff = collectRecentGitDiff(workDir);

        // 若开启了本地 Mock 模式或尚未填写大模型 API Key，走本地规则感知模拟引擎（零门槛开箱即验）
        if (mockEnabled || apiKey == null || apiKey.isBlank()) {
            log.info("[AI诊断] 当前为本地模拟诊断模式 (mockEnabled={}, apiKeyConfigured={})",
                    mockEnabled, apiKey != null && !apiKey.isBlank());
            return buildLocalSmartDiagnosis(project.getName(), stepDesc, errorSummary, gitDiff, null);
        }

        // 调用真实大模型兼容接口
        try {
            return callOpenAiCompatibleApi(project.getName(), stepDesc, errorSummary, gitDiff);
        } catch (Exception e) {
            log.warn("[AI诊断] 调用外部大模型接口失败，自动触发优雅降级: {}", e.getMessage());
            return buildLocalSmartDiagnosis(project.getName(), stepDesc, errorSummary, gitDiff, e.getMessage());
        }
    }

    /**
     * 使用 JDK 17 原生 HttpClient 调用兼容 OpenAI Chat Completions 协议的大模型接口
     */
    private String callOpenAiCompatibleApi(String projectName,
                                           String stepDesc,
                                           String errorSummary,
                                           String gitDiff) throws Exception {
        String systemPrompt = "你是一位资深的 Java 与 DevOps 持续集成排障专家。"
                + "请根据提供的【失败步骤】、【控制台末尾报错日志】以及【最近 Git 代码改动】，"
                + "用简洁清晰的中文输出 3 点：\n"
                + "1. 【故障根因】：一句话精准指出导致构建/测试失败的直接原因；\n"
                + "2. 【问题定位】：指出具体报错的文件、类名、行号或错误命令参数；\n"
                + "3. 【修复建议】：给出可直接复制执行的修复代码或命令。";

        String userPrompt = String.format(
                "项目名称：%s\n失败位置：%s\n\n=== 控制台末尾报错日志 ===\n%s\n\n=== 最近 Git 代码变更 ===\n%s",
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

    /**
     * 尝试从工作目录提取最近未提交的改动 (git diff HEAD) 或最近一次提交 (git log -1 -p)
     */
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
        return "(当前目录未检测到 Git 变更记录，仅依据控制台报错日志诊断)";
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

    /**
     * 本地规则感知智能模拟诊断（无需 API Key 即可根据常见报错特征给出贴切诊断报告）
     */
    private String buildLocalSmartDiagnosis(String projectName,
                                            String stepDesc,
                                            String errorSummary,
                                            String gitDiff,
                                            String fallbackReason) {
        String err = errorSummary != null ? errorSummary : "";
        String rootCause;
        String locationHint;
        String fixAdvice;

        if (err.contains("/ by zero") || err.contains("ArithmeticException")) {
            rootCause = "单元测试或运行期触发了算术除零异常 (java.lang.ArithmeticException: / by zero)。";
            locationHint = "请查看上方报错堆栈中指向的测试类或业务类具体行号。";
            fixAdvice = "在除法运算前增加除数非零校验（如 `if (divisor == 0) throw new IllegalArgumentException(...)`），或修正测试用例中的模拟入参。";
        } else if (err.contains("COMPILATION ERROR") || err.contains("编译错误") || err.contains("cannot find symbol")) {
            rootCause = "Maven Java 源码编译阶段失败 (COMPILATION ERROR)，存在语法错误、缺少分号或找不到类/方法符号。";
            locationHint = "请重点核查日志中 `[ERROR] /.../xxx.java:[行号,列号]` 标记的源码位置。";
            fixAdvice = "对照报错行修正拼写或导包（import），在本地执行 `mvn test-compile` 验证通过后再重新触发流水线。";
        } else if (err.contains("不是内部或外部命令") || err.contains("command not found")) {
            rootCause = "构建步骤中配置的可执行命令拼写错误，或未加入本机系统环境变量 PATH。";
            locationHint = "触发位置：" + stepDesc;
            fixAdvice = "检查项目的 `stepsConfig` 命令名称拼写是否正确，或在终端验证该命令能否直接运行。";
        } else if (err.contains("HARNESS_TIMEOUT")) {
            rootCause = "构建命令执行时间超过平台安全阈值，已被守护线程强制终止进程树。";
            locationHint = "触发位置：" + stepDesc;
            fixAdvice = "排查命令是否存在阻塞等待用户输入、死循环或网络拉取卡死；若属正常耗时构建，可在 `application.yml` 调大 `harness.runner.step-timeout-seconds`。";
        } else if (err.contains("工作目录不存在")) {
            rootCause = "项目配置的本机工作目录 (workDir) 路径无效或已被移动删除。";
            locationHint = err;
            fixAdvice = "请调用 `PUT /api/projects/{id}` 将 `workDir` 修改为本机真实存在的项目文件夹路径。";
        } else {
            rootCause = "构建子进程返回了非零退出码，命令执行未通过。";
            locationHint = "失败步骤：" + stepDesc;
            fixAdvice = "请结合末尾错误摘要最后 10 行报错信息检查测试断言、数据库连接或依赖配置。";
        }

        String header = fallbackReason == null
                ? "【智能诊断报告（本地规则模拟模式 —— 在 application.yml 配置 API Key 并设 mock-enabled: false 可切换真实大模型）】"
                : "【智能诊断报告（外部大模型调用降级: " + fallbackReason + "）】";

        boolean hasGitContext = gitDiff != null && !gitDiff.startsWith("(");
        return String.format("%s\n"
                        + "1. 【故障根因】：%s\n"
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
