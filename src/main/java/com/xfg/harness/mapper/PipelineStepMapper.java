package com.xfg.harness.mapper;

import com.xfg.harness.entity.PipelineStep;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 流水线步骤执行明细 MyBatis Mapper (Day 7 新增残留步骤状态收敛)
 */
public interface PipelineStepMapper {

    int insert(PipelineStep step);

    List<PipelineStep> selectByRunId(@Param("runId") Long runId);

    int updateById(PipelineStep step);

    /**
     * 服务重启时，将残留的 RUNNING 步骤置为 FAILED、残留的 PENDING 步骤置为 SKIPPED (Day 7)
     */
    int recoverStaleSteps();
}
