package com.xfg.harness.controller;

import com.xfg.harness.common.Result;
import com.xfg.harness.sandbox.DockerDaemonProbe;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 容器沙箱环境探针状态查询接口 (供前端控制台顶部实时展示 Docker Engine 就绪状态)
 */
@RestController
@RequestMapping("/api/sandbox")
public class SandboxController {

    private final DockerDaemonProbe dockerDaemonProbe;

    public SandboxController(DockerDaemonProbe dockerDaemonProbe) {
        this.dockerDaemonProbe = dockerDaemonProbe;
    }

    @GetMapping("/status")
    public Result<DockerDaemonProbe.ProbeSnapshot> getSandboxStatus(
            @RequestParam(defaultValue = "false") boolean refresh) {
        return Result.success(dockerDaemonProbe.probe(refresh));
    }
}
