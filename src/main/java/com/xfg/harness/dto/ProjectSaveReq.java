package com.xfg.harness.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 新增或修改项目的请求参数 DTO
 */
public class ProjectSaveReq {

    @NotBlank(message = "项目名称不能为空")
    private String name;

    private String description;

    @NotBlank(message = "本机工作目录 workDir 不能为空")
    private String workDir;

    @NotBlank(message = "构建步骤配置 stepsConfig 不能为空")
    private String stepsConfig;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getWorkDir() {
        return workDir;
    }

    public void setWorkDir(String workDir) {
        this.workDir = workDir;
    }

    public String getStepsConfig() {
        return stepsConfig;
    }

    public void setStepsConfig(String stepsConfig) {
        this.stepsConfig = stepsConfig;
    }
}
