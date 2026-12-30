package com.xfg.harness.dto;

/**
 * 对应 t_project.steps_config JSON 数组中的单个步骤结构
 * 示例: {"name": "检查JDK版本", "cmd": "java -version"}
 */
public class StepConfigItem {

    private String name;
    private String cmd;

    public StepConfigItem() {
    }

    public StepConfigItem(String name, String cmd) {
        this.name = name;
        this.cmd = cmd;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getCmd() {
        return cmd;
    }

    public void setCmd(String cmd) {
        this.cmd = cmd;
    }
}
