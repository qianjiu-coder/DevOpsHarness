package com.xfg.harness.config;

import com.xfg.harness.mapper.PipelineRunMapper;
import com.xfg.harness.mapper.PipelineStepMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 服务启动自愈补偿器 (Day 7 可靠性加固 - 面试高分亮点)
 *
 * 解决痛点：如果某条流水线正在后台 RUNNING，此时服务器断电、OOM 或开发者重启了 Spring Boot，
 * 内存中的异步线程已经消失，若不做启动补偿，数据库里的记录会永远卡死在 RUNNING 状态。
 */
@Component
public class PipelineStartupRecoveryRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(PipelineStartupRecoveryRunner.class);

    private final PipelineRunMapper pipelineRunMapper;
    private final PipelineStepMapper pipelineStepMapper;

    public PipelineStartupRecoveryRunner(PipelineRunMapper pipelineRunMapper,
                                         PipelineStepMapper pipelineStepMapper) {
        this.pipelineRunMapper = pipelineRunMapper;
        this.pipelineStepMapper = pipelineStepMapper;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            int recoveredSteps = pipelineStepMapper.recoverStaleSteps();
            int recoveredRuns = pipelineRunMapper.recoverStaleRuns(
                    "服务重启中断：上次运行期间进程退出，启动自愈机制已自动将该记录收敛为 FAILED",
                    LocalDateTime.now());
            if (recoveredRuns > 0 || recoveredSteps > 0) {
                log.warn("[启动自愈补偿] 检测到上次非正常中断任务，已自动修复收敛 {} 条流水线主记录、{} 条步骤记录！",
                        recoveredRuns, recoveredSteps);
            } else {
                log.info("[启动自愈检查] 未发现异常残留的 RUNNING/PENDING 僵死任务，状态健康。");
            }
        } catch (Exception e) {
            log.warn("[启动自愈检查跳过] 数据库连接尚未就绪或表未初始化: {}", e.getMessage());
        }
    }
}
