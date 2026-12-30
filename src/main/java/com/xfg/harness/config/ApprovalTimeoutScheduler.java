package com.xfg.harness.config;

import com.xfg.harness.common.ApprovalStatus;
import com.xfg.harness.common.PipelineStatus;
import com.xfg.harness.entity.PipelineApproval;
import com.xfg.harness.mapper.PipelineApprovalMapper;
import com.xfg.harness.mapper.PipelineRunMapper;
import com.xfg.harness.mapper.PipelineStepMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 人工审批超时自动巡检收敛器 (Week 2 状态机兜底治理)
 *
 * 解决痛点：若流水线进入 WAITING_APPROVAL 后长时间无人审批，不能永远处于悬空状态；
 * 每 30 秒扫描一次已超过 expire_time 的待审批单，利用 CAS 安全收敛为 EXPIRED / REJECTED 并跳过剩余步骤。
 */
@Component
public class ApprovalTimeoutScheduler {

    private static final Logger log = LoggerFactory.getLogger(ApprovalTimeoutScheduler.class);

    private final PipelineApprovalMapper pipelineApprovalMapper;
    private final PipelineRunMapper pipelineRunMapper;
    private final PipelineStepMapper pipelineStepMapper;

    public ApprovalTimeoutScheduler(PipelineApprovalMapper pipelineApprovalMapper,
                                    PipelineRunMapper pipelineRunMapper,
                                    PipelineStepMapper pipelineStepMapper) {
        this.pipelineApprovalMapper = pipelineApprovalMapper;
        this.pipelineRunMapper = pipelineRunMapper;
        this.pipelineStepMapper = pipelineStepMapper;
    }

    @Scheduled(fixedDelay = 30_000L, initialDelay = 15_000L)
    public void sweepExpiredApprovals() {
        try {
            LocalDateTime now = LocalDateTime.now();
            List<PipelineApproval> expiredList = pipelineApprovalMapper.selectExpiredPending(now);
            if (expiredList == null || expiredList.isEmpty()) {
                return;
            }

            for (PipelineApproval ticket : expiredList) {
                String timeoutMsg = "超过人工审批有效等待时限 (截止时间: " + ticket.getExpireTime() + ")，系统已自动超时关闭";
                int ticketWon = pipelineApprovalMapper.casDecide(
                        ticket.getId(), ApprovalStatus.EXPIRED, "SYSTEM_TIMEOUT", timeoutMsg, now);
                if (ticketWon == 0) {
                    continue;
                }

                int runWon = pipelineRunMapper.casTransitionStatus(
                        ticket.getRunId(), PipelineStatus.WAITING_APPROVAL,
                        PipelineStatus.REJECTED, timeoutMsg, now);
                if (runWon > 0) {
                    pipelineStepMapper.skipPendingStepsFromOrder(ticket.getRunId(), ticket.getStepOrder());
                    log.warn("[审批超时自动收敛] runId={}, approvalId={} 已超时关闭为 REJECTED",
                            ticket.getRunId(), ticket.getId());
                }
            }
        } catch (Exception e) {
            log.debug("审批超时巡检跳过: {}", e.getMessage());
        }
    }
}
