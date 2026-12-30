package com.xfg.harness.service;

import com.xfg.harness.entity.PipelineStep;
import com.xfg.harness.entity.Project;

import java.io.File;

/**
 * AI 构建故障智能诊断服务接口 (Day 5 核心组件)
 */
public interface AiDiagnosisService {

    /**
     * 结合失败步骤信息、控制台末尾报错日志与本地工作区最近代码改动 (Git Diff)，生成结构化中文排障建议
     *
     * @param project      项目配置
     * @param failedStep   失败的步骤对象 (可能为空，如目录校验阶段即失败)
     * @param errorSummary 错误日志摘要
     * @param workDir      项目本机工作目录
     * @return 中文故障根因分析与修复建议文本
     */
    String diagnoseFailure(Project project, PipelineStep failedStep, String errorSummary, File workDir);
}
