package com.xfg.harness;

import com.xfg.harness.common.ApprovalStatus;
import com.xfg.harness.common.PipelineStatus;
import com.xfg.harness.dto.ApprovalDecisionReq;
import com.xfg.harness.entity.PipelineApproval;
import com.xfg.harness.entity.PipelineRun;
import com.xfg.harness.entity.Project;
import com.xfg.harness.manager.PipelineAsyncExecutor;
import com.xfg.harness.manager.PipelineHistoryLogFormatter;
import com.xfg.harness.manager.SseLogBroadcaster;
import com.xfg.harness.mapper.PipelineApprovalMapper;
import com.xfg.harness.mapper.PipelineRunMapper;
import com.xfg.harness.mapper.PipelineStepMapper;
import com.xfg.harness.service.AiDiagnosisService;
import com.xfg.harness.service.ProjectService;
import com.xfg.harness.service.impl.PipelineRunServiceImpl;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.LocalDateTime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Week 2 人工审批挂起 CAS 幂等防重入与断点唤醒测试
 */
class ApprovalCasConcurrencyServiceTest {

    private ProjectService projectService;
    private PipelineRunMapper runMapper;
    private PipelineStepMapper stepMapper;
    private PipelineApprovalMapper approvalMapper;
    private PipelineAsyncExecutor asyncExecutor;
    private PipelineRunServiceImpl pipelineRunService;

    @BeforeEach
    void setUp() {
        projectService = Mockito.mock(ProjectService.class);
        runMapper = Mockito.mock(PipelineRunMapper.class);
        stepMapper = Mockito.mock(PipelineStepMapper.class);
        approvalMapper = Mockito.mock(PipelineApprovalMapper.class);
        asyncExecutor = Mockito.mock(PipelineAsyncExecutor.class);
        SseLogBroadcaster broadcaster = Mockito.mock(SseLogBroadcaster.class);
        PipelineHistoryLogFormatter formatter = Mockito.mock(PipelineHistoryLogFormatter.class);
        AiDiagnosisService aiService = Mockito.mock(AiDiagnosisService.class);

        pipelineRunService = new PipelineRunServiceImpl(
                projectService, runMapper, stepMapper, approvalMapper,
                asyncExecutor, broadcaster, formatter, aiService
        );
    }

    @Test
    void shouldResumePipelineFromCheckpointWhenCasSucceeds() {
        Long runId = 500L;
        PipelineRun waitingRun = new PipelineRun();
        waitingRun.setId(runId);
        waitingRun.setProjectId(10L);
        waitingRun.setStatus(PipelineStatus.WAITING_APPROVAL);

        PipelineApproval pendingTicket = new PipelineApproval();
        pendingTicket.setId(91L);
        pendingTicket.setRunId(runId);
        pendingTicket.setStepOrder(2);
        pendingTicket.setGateType(ApprovalStatus.GATE_STEP);
        pendingTicket.setStatus(ApprovalStatus.PENDING);
        pendingTicket.setExpireTime(LocalDateTime.now().plusMinutes(30));

        Project project = new Project();
        project.setId(10L);
        project.setName("prod-order-service");

        when(runMapper.selectById(runId)).thenReturn(waitingRun);
        when(approvalMapper.selectPendingByRunId(runId)).thenReturn(pendingTicket);
        when(approvalMapper.casDecide(eq(91L), eq(ApprovalStatus.APPROVED), eq("张工"), any(), any())).thenReturn(1);
        when(runMapper.casTransitionStatus(runId, PipelineStatus.WAITING_APPROVAL, PipelineStatus.RUNNING, null, null))
                .thenReturn(1);
        when(projectService.getProjectById(10L)).thenReturn(project);
        when(approvalMapper.selectById(91L)).thenReturn(pendingTicket);

        pipelineRunService.approveRun(runId, new ApprovalDecisionReq("张工", "核验通过"));

        verify(asyncExecutor, times(1)).resumePipelineAsync(eq(runId), eq(project), eq(pendingTicket));
    }

    @Test
    void shouldRejectDuplicateConcurrentApproveWhenCasReturnsZero() {
        Long runId = 501L;
        PipelineRun waitingRun = new PipelineRun();
        waitingRun.setId(runId);
        waitingRun.setProjectId(10L);
        waitingRun.setStatus(PipelineStatus.WAITING_APPROVAL);

        PipelineApproval pendingTicket = new PipelineApproval();
        pendingTicket.setId(92L);
        pendingTicket.setRunId(runId);
        pendingTicket.setStepOrder(1);
        pendingTicket.setStatus(ApprovalStatus.PENDING);
        pendingTicket.setExpireTime(LocalDateTime.now().plusMinutes(30));

        when(runMapper.selectById(runId)).thenReturn(waitingRun);
        when(approvalMapper.selectPendingByRunId(runId)).thenReturn(pendingTicket);
        // 模拟另一个管理员毫秒级并发抢先完成了 CAS 更新，本次受影响行数为 0
        when(approvalMapper.casDecide(eq(92L), eq(ApprovalStatus.APPROVED), any(), any(), any())).thenReturn(0);

        Assertions.assertThrows(IllegalArgumentException.class,
                () -> pipelineRunService.approveRun(runId, new ApprovalDecisionReq("李工", "重复点击")));

        // 严格保证绝不会二次触发后台续跑投递
        verify(asyncExecutor, never()).resumePipelineAsync(any(), any(), any());
    }
}
