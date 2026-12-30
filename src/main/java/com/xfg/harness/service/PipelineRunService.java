package com.xfg.harness.service;

import com.xfg.harness.dto.ApprovalDecisionReq;
import com.xfg.harness.entity.PipelineApproval;
import com.xfg.harness.entity.PipelineRun;
import com.xfg.harness.entity.PipelineStep;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

/**
 * 流水线运行编排与人工审批业务接口 (Week 1 + Week 2)
 */
public interface PipelineRunService {

    /**
     * 触发一条构建流水线（兼容默认项目环境配置）
     */
    Long triggerRun(Long projectId);

    /**
     * 触发构建流水线并支持临时指定目标环境（如 DEV / STAGING / PROD）
     */
    Long triggerRun(Long projectId, String overrideEnvType, String triggerBy);

    /**
     * 由 Git Webhook Push 事件自动触发构建流水线，预置推送分支、Commit SHA 与提交说明
     */
    Long triggerWebhookRun(Long projectId,
                           String gitBranch,
                           String gitCommitSha,
                           String gitCommitMsg,
                           String triggerBy);

    /**
     * 查询某次运行的详情
     */
    PipelineRun getRunById(Long runId);

    /**
     * 查询某项目下的历史运行列表
     */
    List<PipelineRun> listRunsByProject(Long projectId);

    /**
     * 查询某次运行下的所有步骤执行明细与沙箱审计日志
     */
    List<PipelineStep> listStepsByRun(Long runId);

    /**
     * 查询某次运行下的全部人工审批挂起与裁决记录 (Week 2)
     */
    List<PipelineApproval> listApprovalsByRun(Long runId);

    /**
     * 人工审批通过：CAS 原子唤醒 WAITING_APPROVAL 流水线，并异步从挂起断点续跑 (Week 2)
     */
    PipelineRun approveRun(Long runId, ApprovalDecisionReq req);

    /**
     * 人工审批驳回：CAS 原子将 WAITING_APPROVAL 流水线收敛为 REJECTED，并跳过后续步骤 (Week 2)
     */
    PipelineRun rejectRun(Long runId, ApprovalDecisionReq req);

    /**
     * 订阅某次运行的 SSE 实时日志流；若已挂起或已结束则自动回放数据库完整历史
     */
    SseEmitter subscribeRunLogs(Long runId);

    /**
     * 手动对某次失败或被策略门禁阻断的运行记录重新触发 AI 诊断
     */
    String reDiagnoseFailedRun(Long runId);
}
