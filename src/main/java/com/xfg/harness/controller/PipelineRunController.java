package com.xfg.harness.controller;

import com.xfg.harness.common.Result;
import com.xfg.harness.entity.PipelineRun;
import com.xfg.harness.entity.PipelineStep;
import com.xfg.harness.service.PipelineRunService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

/**
 * 流水线触发、状态查询、SSE 实时日志流与 AI 排障 Controller (Day 5 完整版)
 */
@RestController
@RequestMapping("/api/pipeline")
public class PipelineRunController {

    private final PipelineRunService pipelineRunService;

    public PipelineRunController(PipelineRunService pipelineRunService) {
        this.pipelineRunService = pipelineRunService;
    }

    /**
     * 触发某项目的构建流水线
     */
    @PostMapping("/trigger")
    public Result<Long> trigger(@RequestParam Long projectId) {
        return Result.success(pipelineRunService.triggerRun(projectId));
    }

    /**
     * 查询单次运行主状态、耗时、错误摘要与 AI 诊断报告
     */
    @GetMapping("/runs/{runId}")
    public Result<PipelineRun> getRun(@PathVariable Long runId) {
        return Result.success(pipelineRunService.getRunById(runId));
    }

    /**
     * 查询单次运行下的所有步骤执行明细与完整控制台日志
     */
    @GetMapping("/runs/{runId}/steps")
    public Result<List<PipelineStep>> listSteps(@PathVariable Long runId) {
        return Result.success(pipelineRunService.listStepsByRun(runId));
    }

    /**
     * 查询指定项目的历史构建列表
     */
    @GetMapping("/runs")
    public Result<List<PipelineRun>> listRuns(@RequestParam Long projectId) {
        return Result.success(pipelineRunService.listRunsByProject(projectId));
    }

    /**
     * 实时订阅指定 runId 的控制台滚动日志流 (Day 4)
     */
    @GetMapping(value = "/runs/{runId}/stream", produces = "text/event-stream;charset=UTF-8")
    public SseEmitter streamLogs(@PathVariable Long runId, HttpServletResponse response) {
        response.setContentType("text/event-stream;charset=UTF-8");
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Cache-Control", "no-cache");
        return pipelineRunService.subscribeRunLogs(runId);
    }

    /**
     * 手动对某次失败构建重新触发 AI 故障诊断 (Day 5)
     */
    @PostMapping("/runs/{runId}/diagnose")
    public Result<String> reDiagnose(@PathVariable Long runId) {
        return Result.success(pipelineRunService.reDiagnoseFailedRun(runId));
    }
}
