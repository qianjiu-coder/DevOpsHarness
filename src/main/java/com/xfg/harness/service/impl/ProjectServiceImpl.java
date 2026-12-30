package com.xfg.harness.service.impl;

import com.xfg.harness.common.SandboxMode;
import com.xfg.harness.dto.ProjectSaveReq;
import com.xfg.harness.entity.Project;
import com.xfg.harness.mapper.ProjectMapper;
import com.xfg.harness.service.ProjectService;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

/**
 * 项目配置业务实现类 (Week 3 扩展金丝雀灰度权重、SLO 阈值与版本基线规范化校验)
 */
@Service
public class ProjectServiceImpl implements ProjectService {

    private static final Set<String> ALLOWED_ENVS = Set.of("DEV", "STAGING", "PROD");
    private static final Set<String> ALLOWED_NETWORKS = Set.of("bridge", "none");
    private static final String DEFAULT_DOCKER_IMAGE = "maven:3.9.6-eclipse-temurin-17";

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
        fillAndNormalizeProject(project, req);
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
        fillAndNormalizeProject(update, req);
        projectMapper.updateById(update);
        return projectMapper.selectById(id);
    }

    @Override
    public void deleteProject(Long id) {
        getProjectById(id);
        projectMapper.deleteById(id);
    }

    private void fillAndNormalizeProject(Project target, ProjectSaveReq req) {
        target.setName(req.getName().trim());
        target.setDescription(req.getDescription());
        target.setWorkDir(req.getWorkDir().trim());
        target.setStepsConfig(req.getStepsConfig().trim());

        String env = (req.getEnvType() == null || req.getEnvType().isBlank())
                ? "DEV" : req.getEnvType().trim().toUpperCase();
        if (!ALLOWED_ENVS.contains(env)) {
            throw new IllegalArgumentException("不支持的发布环境类型: " + env + "（仅支持 DEV / STAGING / PROD）");
        }
        target.setEnvType(env);
        target.setRequireApproval(Boolean.TRUE.equals(req.getRequireApproval()));
        target.setSandboxMode(SandboxMode.normalize(req.getSandboxMode()));

        String image = (req.getDockerImage() == null || req.getDockerImage().isBlank())
                ? DEFAULT_DOCKER_IMAGE : req.getDockerImage().trim();
        target.setDockerImage(image);

        String cpu = (req.getDockerCpuLimit() == null || req.getDockerCpuLimit().isBlank())
                ? "1.0" : req.getDockerCpuLimit().trim();
        target.setDockerCpuLimit(cpu);

        String mem = (req.getDockerMemLimit() == null || req.getDockerMemLimit().isBlank())
                ? "512m" : req.getDockerMemLimit().trim();
        target.setDockerMemLimit(mem);

        String net = (req.getDockerNetwork() == null || req.getDockerNetwork().isBlank())
                ? "bridge" : req.getDockerNetwork().trim().toLowerCase();
        if (!ALLOWED_NETWORKS.contains(net)) {
            throw new IllegalArgumentException("不支持的容器网络隔离模式: " + net + "（仅支持 bridge / none）");
        }
        target.setDockerNetwork(net);

        // Week 3 金丝雀灰度策略字段规范化
        target.setCanaryEnabled(Boolean.TRUE.equals(req.getCanaryEnabled()));

        int weight = req.getCanaryWeight() != null ? req.getCanaryWeight() : 5;
        if (weight < 1 || weight > 100) {
            throw new IllegalArgumentException("灰度分流比例 canaryWeight 必须在 1~100 之间");
        }
        target.setCanaryWeight(weight);

        double threshold = req.getErrorThresholdPct() != null ? req.getErrorThresholdPct() : 10.0;
        if (threshold <= 0.0 || threshold > 100.0) {
            throw new IllegalArgumentException("报错率熔断红线 errorThresholdPct 必须在 (0, 100] 之间");
        }
        target.setErrorThresholdPct(threshold);

        int minSample = req.getMinSampleSize() != null ? req.getMinSampleSize() : 5;
        if (minSample < 1) {
            throw new IllegalArgumentException("最小置信样本数 minSampleSize 必须 >= 1");
        }
        target.setMinSampleSize(minSample);

        int observeSec = req.getCanaryObserveSeconds() != null ? req.getCanaryObserveSeconds() : 8;
        target.setCanaryObserveSeconds(Math.max(3, Math.min(observeSec, 300)));

        String stableVer = (req.getStableVersion() == null || req.getStableVersion().isBlank())
                ? "v1.0.0-stable" : req.getStableVersion().trim();
        target.setStableVersion(stableVer);

        String canaryVer = (req.getCanaryVersion() == null || req.getCanaryVersion().isBlank())
                ? "v1.1.0-canary" : req.getCanaryVersion().trim();
        target.setCanaryVersion(canaryVer);

        int faultRate = req.getMockCanaryFaultRate() != null ? req.getMockCanaryFaultRate() : 0;
        target.setMockCanaryFaultRate(Math.max(0, Math.min(faultRate, 100)));
    }
}
