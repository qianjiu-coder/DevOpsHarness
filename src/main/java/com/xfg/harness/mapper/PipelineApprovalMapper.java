package com.xfg.harness.mapper;

import com.xfg.harness.entity.PipelineApproval;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 人工审批单据 MyBatis Mapper (Week 2 核心持久化与 CAS 幂等裁决接口)
 */
public interface PipelineApprovalMapper {

    int insert(PipelineApproval approval);

    PipelineApproval selectById(@Param("id") Long id);

    /**
     * 查询某条流水线当前处于 PENDING 的待审批单据
     */
    PipelineApproval selectPendingByRunId(@Param("runId") Long runId);

    /**
     * 查询某条流水线的全部历史审批记录（按时间升序）
     */
    List<PipelineApproval> selectByRunId(@Param("runId") Long runId);

    /**
     * 扫描已超过 expire_time 仍处于 PENDING 状态的超时审批单
     */
    List<PipelineApproval> selectExpiredPending(@Param("now") LocalDateTime now);

    /**
     * CAS 原子更新审批单状态 (WHERE id = #{id} AND status = 'PENDING')
     */
    int casDecide(@Param("id") Long id,
                  @Param("targetStatus") String targetStatus,
                  @Param("approver") String approver,
                  @Param("approvalComment") String approvalComment,
                  @Param("decideTime") LocalDateTime decideTime);
}
