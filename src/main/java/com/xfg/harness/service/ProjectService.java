package com.xfg.harness.service;

import com.xfg.harness.dto.ProjectSaveReq;
import com.xfg.harness.entity.Project;

import java.util.List;

/**
 * 项目配置业务层接口 (Day 1 核心实现)
 */
public interface ProjectService {

    Project createProject(ProjectSaveReq req);

    Project getProjectById(Long id);

    Project getProjectByName(String name);

    List<Project> listProjects();

    Project updateProject(Long id, ProjectSaveReq req);

    void deleteProject(Long id);
}
