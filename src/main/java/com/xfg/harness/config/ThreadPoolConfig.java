package com.xfg.harness.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 流水线异步执行专用线程池配置 (Day 2 异步触发构建时直接通过 @Async("pipelineExecutor") 使用)
 */
@Configuration
public class ThreadPoolConfig {

    @Bean("pipelineExecutor")
    public Executor pipelineExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        // 同时最多并发执行 2 条本地构建流水线，保护本机 CPU 与内存
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        // 有界阻塞队列，防止无限堆积导致 OOM
        executor.setQueueCapacity(20);
        executor.setThreadNamePrefix("pipeline-worker-");
        // 队列满时直接抛异常拒绝，由接口层明确告知用户稍后重试
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.initialize();
        return executor;
    }
}
