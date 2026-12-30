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
 * 项目配置业务实现类 (支持真 Git 仓库参数、双端口部署参数与七层 HTTP 反代上游校验)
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
    public Project getProjectByName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("项目名称不能为空");
        }
        Project project = projectMapper.selectByName(name.trim());
        if (project == null) {
            throw new IllegalArgumentException("未找到名称为 [" + name + "] 的交付项目");
        }
        return project;
    }

    @Override
    public List<Project> listProjects() {
        return projectMapper.selectAll();
    }

    @Override
    public Project updateProject(Long id, ProjectSaveReq req) {
        Project current = getProjectById(id);
        Project duplicate = projectMapper.selectByName(req.getName().trim());
        if (duplicate != null && !duplicate.getId().equals(current.getId())) {
            throw new IllegalArgumentException("项目名称已被其他项目占用: " + req.getName());
        }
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
        target.setGitRepoUrl(req.getGitRepoUrl() != null && !req.getGitRepoUrl().isBlank()
                ? req.getGitRepoUrl().trim() : null);
        target.setGitBranch(req.getGitBranch() != null && !req.getGitBranch().isBlank()
                ? req.getGitBranch().trim() : "master");
        target.setWebhookSecret(req.getWebhookSecret() != null && !req.getWebhookSecret().isBlank()
                ? req.getWebhookSecret().trim() : null);
        target.setStepsConfig(req.getStepsConfig().trim());

        String env = (req.getEnvType() == null || req.getEnvType().isBlank())
                ? "DEV" : req.getEnvType().trim().toUpperCase();
        if (!ALLOWED_ENVS.contains(env)) {
            throw new IllegalArgumentException("不支持的发布环境类型: " + env);
        }
        target.setEnvType(env);
        target.setRequireApproval(Boolean.TRUE.equals(req.getRequireApproval()));
        target.setSandboxMode(SandboxMode.normalize(req.getSandboxMode()));

        target.setDockerImage((req.getDockerImage() == null || req.getDockerImage().isBlank())
                ? DEFAULT_DOCKER_IMAGE : req.getDockerImage().trim());
        target.setDockerCpuLimit((req.getDockerCpuLimit() == null || req.getDockerCpuLimit().isBlank())
                ? "1.0" : req.getDockerCpuLimit().trim());
        target.setDockerMemLimit((req.getDockerMemLimit() == null || req.getDockerMemLimit().isBlank())
                ? "512m" : req.getDockerMemLimit().trim());

        String net = (req.getDockerNetwork() == null || req.getDockerNetwork().isBlank())
                ? "bridge" : req.getDockerNetwork().trim().toLowerCase();
        if (!ALLOWED_NETWORKS.contains(net)) {
            throw new IllegalArgumentException("不支持的容器网络隔离模式: " + net);
        }
        target.setDockerNetwork(net);

        // 真双端口进程部署与 HTTP 反代上游参数
        target.setDeployEnabled(Boolean.TRUE.equals(req.getDeployEnabled()));
        target.setArtifactPath((req.getArtifactPath() == null || req.getArtifactPath().isBlank())
                ? "target/demo-order-service.jar" : req.getArtifactPath().trim());
        target.setServiceArgs(req.getServiceArgs() != null ? req.getServiceArgs().trim() : "");

        int sPort = req.getStablePort() != null ? req.getStablePort() : 9081;
        int cPort = req.getCanaryPort() != null ? req.getCanaryPort() : 9082;
        if (Boolean.TRUE.equals(target.getDeployEnabled()) && sPort == cPort) {
            throw new IllegalArgumentException("稳定版实例端口 stablePort 与金丝雀端口 canaryPort 不能相同");
        }
        target.setStablePort(sPort);
        target.setCanaryPort(cPort);

        target.setStableUrl((req.getStableUrl() == null || req.getStableUrl().isBlank())
                ? ("http://127.0.0.1:" + sPort) : req.getStableUrl().trim());
        target.setCanaryUrl((req.getCanaryUrl() == null || req.getCanaryUrl().isBlank())
                ? ("http://127.0.0.1:" + cPort) : req.getCanaryUrl().trim());
        target.setHealthCheckPath((req.getHealthCheckPath() == null || req.getHealthCheckPath().isBlank())
                ? "/health" : req.getHealthCheckPath().trim());
        target.setCanaryProbePath((req.getCanaryProbePath() == null || req.getCanaryProbePath().isBlank())
                ? "/api/orders/quote?sku=SKU_101&qty=2" : req.getCanaryProbePath().trim());
        target.setRollbackCmd(req.getRollbackCmd() != null && !req.getRollbackCmd().isBlank()
                ? req.getRollbackCmd().trim() : null);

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
        target.setMinSampleSize(Math.max(1, minSample));

        int observeSec = req.getCanaryObserveSeconds() != null ? req.getCanaryObserveSeconds() : 8;
        target.setCanaryObserveSeconds(Math.max(3, Math.min(observeSec, 300)));

        target.setStableVersion((req.getStableVersion() == null || req.getStableVersion().isBlank())
                ? "v1.0.0" : req.getStableVersion().trim());
        target.setCanaryVersion((req.getCanaryVersion() == null || req.getCanaryVersion().isBlank())
                ? "v1.1.0" : req.getCanaryVersion().trim());
        target.setMockCanaryFaultRate(req.getMockCanaryFaultRate() != null ? req.getMockCanaryFaultRate() : 0);
    }
}
