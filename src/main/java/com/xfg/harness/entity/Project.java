package com.xfg.harness.entity;

import java.time.LocalDateTime;

/**
 * 对应数据库表: t_project (交付项目配置表)
 */
public class Project {

    private Long id;
    private String name;
    private String description;
    private String workDir;
    private String stepsConfig;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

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

    public LocalDateTime getCreateTime() {
        return createTime;
    }

    public void setCreateTime(LocalDateTime createTime) {
        this.createTime = createTime;
    }

    public LocalDateTime getUpdateTime() {
        return updateTime;
    }

    public void setUpdateTime(LocalDateTime updateTime) {
        this.updateTime = updateTime;
    }
}
