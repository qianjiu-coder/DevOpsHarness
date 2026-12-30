package com.xfg.harness.service.impl;

import com.xfg.harness.dto.ProjectSaveReq;
import com.xfg.harness.entity.Project;
import com.xfg.harness.mapper.ProjectMapper;
import com.xfg.harness.service.ProjectService;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 项目配置业务实现类 (Day 1 已完整实现，可直接测试增删改查)
 */
@Service
public class ProjectServiceImpl implements ProjectService {

    private final ProjectMapper projectMapper;

    public ProjectServiceImpl(ProjectMapper projectMapper) {
        this.projectMapper = projectMapper;
    }

    @Override
    public Project createProject(ProjectSaveReq req) {
        Project existing = projectMapper.selectByName(req.getName().trim());
        if (existing != null) {
            throw new IllegalArgumentException("项目名称已存在: " + req.getName());
        }
        Project project = new Project();
        project.setName(req.getName().trim());
        project.setDescription(req.getDescription());
        project.setWorkDir(req.getWorkDir().trim());
        project.setStepsConfig(req.getStepsConfig().trim());
        projectMapper.insert(project);
        return projectMapper.selectById(project.getId());
    }

    @Override
    public Project getProjectById(Long id) {
        Project project = projectMapper.selectById(id);
        if (project == null) {
            throw new IllegalArgumentException("未找到 ID=" + id + " 的项目配置");
        }
        return project;
    }

    @Override
    public List<Project> listProjects() {
        return projectMapper.selectAll();
    }

    @Override
    public Project updateProject(Long id, ProjectSaveReq req) {
        getProjectById(id);
        Project update = new Project();
        update.setId(id);
        update.setName(req.getName().trim());
        update.setDescription(req.getDescription());
        update.setWorkDir(req.getWorkDir().trim());
        update.setStepsConfig(req.getStepsConfig().trim());
        projectMapper.updateById(update);
        return projectMapper.selectById(id);
    }

    @Override
    public void deleteProject(Long id) {
        getProjectById(id);
        projectMapper.deleteById(id);
    }
}
