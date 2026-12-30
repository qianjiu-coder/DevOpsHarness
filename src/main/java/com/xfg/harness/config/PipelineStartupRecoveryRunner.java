package com.xfg.harness.config;

import com.xfg.harness.mapper.CanaryReleaseMapper;
import com.xfg.harness.mapper.PipelineRunMapper;
import com.xfg.harness.mapper.PipelineStepMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 服务启动自愈补偿器 (Week 3 扩展金丝雀灰度单 Fail-Safe 自动切零保护)
 *
 * 解决痛点：
 * 1. 若构建执行期间服务断电重启，残留的 PENDING/RUNNING 记录收敛为 FAILED；
 * 2. 若 5% 金丝雀灰度观测期间平台自身重启，残留的 CANARY_RUNNING 灰度单必须立即按 Fail-Safe 原则将灰度流量切为 0% 并回滚至稳定基线，绝不让无人看守的新版本悬空在线上；
 * 3. 处于 WAITING_APPROVAL 的人工审批挂起单据完好保留，重启后仍可无缝批准断点续跑。
 */
@Component
public class PipelineStartupRecoveryRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(PipelineStartupRecoveryRunner.class);

    private final PipelineRunMapper pipelineRunMapper;
    private final PipelineStepMapper pipelineStepMapper;
    private final CanaryReleaseMapper canaryReleaseMapper;

    public PipelineStartupRecoveryRunner(PipelineRunMapper pipelineRunMapper,
                                         PipelineStepMapper pipelineStepMapper,
                                         CanaryReleaseMapper canaryReleaseMapper) {
        this.pipelineRunMapper = pipelineRunMapper;
        this.pipelineStepMapper = pipelineStepMapper;
        this.canaryReleaseMapper = canaryReleaseMapper;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            LocalDateTime now = LocalDateTime.now();
            int recoveredCanaries = canaryReleaseMapper.recoverStaleCanaryReleases(
                    "服务重启 Fail-Safe 兜底回滚：灰度观测期间控制面进程重启，已自动将灰度流量清零 (0%) 切回稳定基线",
                    now);
            int recoveredSteps = pipelineStepMapper.recoverStaleSteps();
            int recoveredRuns = pipelineRunMapper.recoverStaleRuns(
                    "服务重启中断：上次运行期间进程退出，启动自愈机制已自动收敛僵死记录",
                    now);
            if (recoveredRuns > 0 || recoveredSteps > 0 || recoveredCanaries > 0) {
                log.warn("[启动自愈补偿] 已自动修复收敛 {} 条流水线主记录、{} 条步骤记录、{} 条未完结灰度发布单！",
                        recoveredRuns, recoveredSteps, recoveredCanaries);
            } else {
                log.info("[启动自愈检查] 未发现异常残留的 RUNNING/CANARY_RUNNING 僵死任务，状态健康。");
            }
        } catch (Exception e) {
            log.warn("[启动自愈检查跳过] 数据库连接尚未就绪或表未初始化: {}", e.getMessage());
        }
    }
}
