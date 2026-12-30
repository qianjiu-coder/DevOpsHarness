package com.xfg.harness.mapper;

import com.xfg.harness.entity.PipelineRun;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 流水线运行记录 MyBatis Mapper (Week 2 新增 CAS 状态流转控制并发审批重入)
 */
public interface PipelineRunMapper {

    int insert(PipelineRun run);

    PipelineRun selectById(@Param("id") Long id);

    List<PipelineRun> selectByProjectId(@Param("projectId") Long projectId);

    int updateById(PipelineRun run);

    /**
     * 基于乐观状态条件的 CAS 更新：仅当当前 status == expectedStatus 时才推进为 targetStatus
     * 返回受影响行数 (1 代表竞争成功，0 代表已被其他并发请求或超时任务抢先处理)
     */
    int casTransitionStatus(@Param("id") Long id,
                            @Param("expectedStatus") String expectedStatus,
                            @Param("targetStatus") String targetStatus,
                            @Param("errorSummary") String errorSummary,
                            @Param("endTime") LocalDateTime endTime);

    /**
     * 服务重启时，仅将上次异常停机残留的 PENDING / RUNNING 僵死记录收敛为 FAILED
     * 注意：处于 WAITING_APPROVAL 的持久化人工挂起任务保留原状态，重启后仍可继续审批续跑！
     */
    int recoverStaleRuns(@Param("errorSummary") String errorSummary,
                         @Param("endTime") LocalDateTime endTime);
}
