package com.xfg.harness.controller;

import com.xfg.harness.common.Result;
import com.xfg.harness.dto.ApprovalDecisionReq;
import com.xfg.harness.entity.PipelineApproval;
import com.xfg.harness.entity.PipelineRun;
import com.xfg.harness.entity.PipelineStep;
import com.xfg.harness.service.PipelineRunService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

/**
 * 流水线触发、状态查询、人工审批唤醒/驳回、SSE 实时日志流与 AI 排障 Controller (Week 2 完整版)
 */
@RestController
@RequestMapping("/api/pipeline")
public class PipelineRunController {

    private final PipelineRunService pipelineRunService;

    public PipelineRunController(PipelineRunService pipelineRunService) {
        this.pipelineRunService = pipelineRunService;
    }

    /**
     * 触发某项目的构建流水线（可选传入 envType 临时覆盖目标环境）
     */
    @PostMapping("/trigger")
    public Result<Long> trigger(@RequestParam Long projectId,
                                @RequestParam(required = false) String envType,
                                @RequestParam(required = false) String triggerBy) {
        return Result.success(pipelineRunService.triggerRun(projectId, envType, triggerBy));
    }

    /**
     * 查询单次运行主状态、门禁审计报告、耗时、错误摘要与 AI 诊断结论
     */
    @GetMapping("/runs/{runId}")
    public Result<PipelineRun> getRun(@PathVariable Long runId) {
        return Result.success(pipelineRunService.getRunById(runId));
    }

    /**
     * 查询单次运行下的所有步骤执行明细与容器隔离快照
     */
    @GetMapping("/runs/{runId}/steps")
    public Result<List<PipelineStep>> listSteps(@PathVariable Long runId) {
        return Result.success(pipelineRunService.listStepsByRun(runId));
    }

    /**
     * 查询单次运行下的全部人工审批挂起与裁决记录 (Week 2)
     */
    @GetMapping("/runs/{runId}/approvals")
    public Result<List<PipelineApproval>> listApprovals(@PathVariable Long runId) {
        return Result.success(pipelineRunService.listApprovalsByRun(runId));
    }

    /**
     * 批准放行处于 WAITING_APPROVAL 状态的流水线，唤醒后台线程从挂起断点续跑 (Week 2)
     */
    @PostMapping("/runs/{runId}/approve")
    public Result<PipelineRun> approveRun(@PathVariable Long runId,
                                          @Valid @RequestBody ApprovalDecisionReq req) {
        return Result.success(pipelineRunService.approveRun(runId, req));
    }

    /**
     * 驳回处于 WAITING_APPROVAL 状态的流水线并终止后续步骤 (Week 2)
     */
    @PostMapping("/runs/{runId}/reject")
    public Result<PipelineRun> rejectRun(@PathVariable Long runId,
                                         @Valid @RequestBody ApprovalDecisionReq req) {
        return Result.success(pipelineRunService.rejectRun(runId, req));
    }

    /**
     * 查询指定项目的历史构建列表
     */
    @GetMapping("/runs")
    public Result<List<PipelineRun>> listRuns(@RequestParam Long projectId) {
        return Result.success(pipelineRunService.listRunsByProject(projectId));
    }

    /**
     * 实时订阅指定 runId 的控制台滚动日志流
     */
    @GetMapping(value = "/runs/{runId}/stream", produces = "text/event-stream;charset=UTF-8")
    public SseEmitter streamLogs(@PathVariable Long runId, HttpServletResponse response) {
        response.setContentType("text/event-stream;charset=UTF-8");
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Cache-Control", "no-cache");
        return pipelineRunService.subscribeRunLogs(runId);
    }

    /**
     * 手动对某次失败或被门禁拦截的构建重新触发 AI 诊断
     */
    @PostMapping("/runs/{runId}/diagnose")
    public Result<String> reDiagnose(@PathVariable Long runId) {
        return Result.success(pipelineRunService.reDiagnoseFailedRun(runId));
    }
}
