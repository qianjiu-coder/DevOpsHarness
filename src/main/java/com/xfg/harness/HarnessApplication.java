package com.xfg.harness;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * MiniHarness 启动类
 * - @MapperScan: 扫描 MyBatis Mapper 接口
 * - @EnableAsync: 支持后台有界线程池异步驱动构建与审批唤醒续跑
 * - @EnableScheduling: 支持人工审批挂起单超时自动收敛巡检 (Week 2)
 */
@SpringBootApplication
@MapperScan("com.xfg.harness.mapper")
@EnableAsync
@EnableScheduling
public class HarnessApplication {

    public static void main(String[] args) {
        SpringApplication.run(HarnessApplication.class, args);
    }
}
