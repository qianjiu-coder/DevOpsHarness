package com.xfg.harness.controller;

import com.xfg.harness.common.CanaryStatus;
import com.xfg.harness.common.Result;
import com.xfg.harness.deploy.InstanceStatusSnapshot;
import com.xfg.harness.deploy.ServiceInstanceManager;
import com.xfg.harness.entity.Project;
import com.xfg.harness.service.ProjectService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 业务微服务双版本真实进程拓扑查询与启停运维接口
 */
@RestController
@RequestMapping("/api/instances")
public class InstanceController {

    private final ProjectService projectService;
    private final ServiceInstanceManager instanceManager;

    public InstanceController(ProjectService projectService,
                              ServiceInstanceManager instanceManager) {
        this.projectService = projectService;
        this.instanceManager = instanceManager;
    }

    /**
     * 实时探测项目的 STABLE (:9081) 与 CANARY (:9082) 真实 HTTP /health 状态、进程 PID 与在线版本号
     */
    @GetMapping("/projects/{projectId}")
    public Result<Map<String, InstanceStatusSnapshot>> getTopology(@PathVariable Long projectId) {
        Project project = projectService.getProjectById(projectId);
        return Result.success(instanceManager.inspectProjectTopology(project));
    }

    /**
     * 手动确保/拉起项目的稳定基线实例
     */
    @PostMapping("/projects/{projectId}/start-stable")
    public Result<InstanceStatusSnapshot> startStable(@PathVariable Long projectId) throws Exception {
        Project project = projectService.getProjectById(projectId);
        return Result.success(instanceManager.ensureBaselineRunning(project, null));
    }

    /**
     * 手动停止项目的受管实例（释放本机端口与内存）
     */
    @PostMapping("/projects/{projectId}/stop-all")
    public Result<Map<String, InstanceStatusSnapshot>> stopAll(@PathVariable Long projectId) {
        Project project = projectService.getProjectById(projectId);
        instanceManager.stopManagedSlotQuietly(projectId, CanaryStatus.TARGET_CANARY, null);
        instanceManager.stopManagedSlotQuietly(projectId, CanaryStatus.TARGET_STABLE, null);
        return Result.success(instanceManager.inspectProjectTopology(project));
    }
}
