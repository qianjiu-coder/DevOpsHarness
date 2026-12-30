package com.xfg.harness.mapper;

import com.xfg.harness.entity.PipelineStep;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 流水线步骤执行明细 MyBatis Mapper (Week 2 精确过滤仅回收僵死运行主单下的残留步骤)
 */
public interface PipelineStepMapper {

    int insert(PipelineStep step);

    List<PipelineStep> selectByRunId(@Param("runId") Long runId);

    int updateById(PipelineStep step);

    /**
     * 将指定 runId 下从 fromStepOrder 开始仍处于 PENDING / WAITING_APPROVAL 的步骤批量置为 SKIPPED
     */
    int skipPendingStepsFromOrder(@Param("runId") Long runId,
                                  @Param("fromStepOrder") Integer fromStepOrder);

    /**
     * 服务重启时，仅针对主表处于 PENDING / RUNNING 的僵死流水线收敛其未完成步骤
     * 绝不误杀处于 WAITING_APPROVAL 挂起流水线中的待续跑步骤！
     */
    int recoverStaleSteps();
}
