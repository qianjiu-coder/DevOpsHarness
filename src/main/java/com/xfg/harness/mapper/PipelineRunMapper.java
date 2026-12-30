package com.xfg.harness.mapper;

import com.xfg.harness.entity.PipelineRun;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 流水线运行记录 MyBatis Mapper (Day 7 新增启动自愈补偿批量更新)
 */
public interface PipelineRunMapper {

    int insert(PipelineRun run);

    PipelineRun selectById(@Param("id") Long id);

    List<PipelineRun> selectByProjectId(@Param("projectId") Long projectId);

    int updateById(PipelineRun run);

    /**
     * 服务重启时，将上次异常停机残留的 PENDING / RUNNING 僵死记录统一收敛为 FAILED (Day 7)
     */
    int recoverStaleRuns(@Param("errorSummary") String errorSummary,
                         @Param("endTime") LocalDateTime endTime);
}
