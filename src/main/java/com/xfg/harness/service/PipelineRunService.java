package com.xfg.harness.service;

import com.xfg.harness.entity.PipelineRun;
import com.xfg.harness.entity.PipelineStep;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

/**
 * 流水线运行编排业务接口 (Day 2 ~ Day 5 完整接口定义)
 */
public interface PipelineRunService {

    /**
     * 触发一条构建流水线，立即落库 PENDING 记录并返回 runId
     */
    Long triggerRun(Long projectId);

    /**
     * 查询某次运行的详情 (含状态、错误摘要与 AI 诊断结论)
     */
    PipelineRun getRunById(Long runId);

    /**
     * 查询某项目下的历史运行列表
     */
    List<PipelineRun> listRunsByProject(Long projectId);

    /**
     * 查询某次运行下的所有步骤执行明细与完整控制台日志 (Day 3)
     */
    List<PipelineStep> listStepsByRun(Long runId);

    /**
     * 订阅某次运行的 SSE 实时日志流；若已运行结束则自动回放数据库历史日志 (Day 4)
     */
    SseEmitter subscribeRunLogs(Long runId);

    /**
     * 手动对某次已失败的运行记录重新触发 AI 故障诊断 (Day 5，方便后续填入真实 API Key 后重测)
     */
    String reDiagnoseFailedRun(Long runId);
}
