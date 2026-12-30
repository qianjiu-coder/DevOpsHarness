package com.xfg.harness.mapper;

import com.xfg.harness.entity.CanaryRelease;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * 金丝雀灰度发布单 MyBatis Mapper (Week 3 核心持久化与 CAS 原子熔断/晋升接口)
 */
public interface CanaryReleaseMapper {

    int insert(CanaryRelease release);

    CanaryRelease selectById(@Param("id") Long id);

    CanaryRelease selectByRunId(@Param("runId") Long runId);

    CanaryRelease selectActiveByProjectId(@Param("projectId") Long projectId);

    int updateMetricsSnapshot(CanaryRelease release);

    /**
     * CAS 原子收敛灰度发布终态 (WHERE id = #{id} AND status = 'CANARY_RUNNING')
     * 确保网关实时请求熔断与后台巡检线程并发触发时，回滚或转正动作严格执行且仅执行一次！
     */
    int casCompleteRelease(CanaryRelease release);

    /**
     * 服务异常停机重启时，将残留无人看守的 CANARY_RUNNING 灰度单按 Fail-Safe 安全兜底原则自动切零回滚
     */
    int recoverStaleCanaryReleases(@Param("rollbackReason") String rollbackReason,
                                   @Param("endTime") LocalDateTime endTime);
}
