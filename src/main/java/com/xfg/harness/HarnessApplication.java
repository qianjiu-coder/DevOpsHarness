package com.xfg.harness;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * MiniHarness 启动类
 * 开启 @MapperScan 扫描 MyBatis 接口，开启 @EnableAsync 支持后台线程池异步跑流水线
 */
@SpringBootApplication
@MapperScan("com.xfg.harness.mapper")
@EnableAsync
public class HarnessApplication {

    public static void main(String[] args) {
        SpringApplication.run(HarnessApplication.class, args);
    }
}
