package com.xfg.harness.controller;

import com.xfg.harness.common.Result;
import com.xfg.harness.dto.ProjectSaveReq;
import com.xfg.harness.entity.Project;
import com.xfg.harness.service.ProjectService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 项目配置管理 Controller (Day 1 开箱即用验收接口)
 */
@RestController
@RequestMapping("/api/projects")
public class ProjectController {

    private final ProjectService projectService;

    public ProjectController(ProjectService projectService) {
        this.projectService = projectService;
    }

    /**
     * 查询所有项目列表
     * 浏览器直接访问: http://localhost:8080/api/projects
     */
    @GetMapping
    public Result<List<Project>> listProjects() {
        return Result.success(projectService.listProjects());
    }

    /**
     * 查询单个项目详情
     */
    @GetMapping("/{id}")
    public Result<Project> getProject(@PathVariable Long id) {
        return Result.success(projectService.getProjectById(id));
    }

    /**
     * 新增项目配置
     */
    @PostMapping
    public Result<Project> createProject(@Valid @RequestBody ProjectSaveReq req) {
        return Result.success(projectService.createProject(req));
    }

    /**
     * 更新项目配置
     */
    @PutMapping("/{id}")
    public Result<Project> updateProject(@PathVariable Long id,
                                         @Valid @RequestBody ProjectSaveReq req) {
        return Result.success(projectService.updateProject(id, req));
    }

    /**
     * 删除项目配置
     */
    @DeleteMapping("/{id}")
    public Result<Void> deleteProject(@PathVariable Long id) {
        projectService.deleteProject(id);
        return Result.success();
    }
}
