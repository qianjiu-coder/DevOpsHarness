package com.xfg.harness.policy.handler;

import com.xfg.harness.dto.StepConfigItem;
import com.xfg.harness.policy.PolicyChain;
import com.xfg.harness.policy.PolicyContext;
import com.xfg.harness.policy.ReleasePolicyHandler;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Pattern;

/**
 * [门禁节点 1 · Order=10] 高危命令安全红线门禁
 *
 * 扫描全部构建/部署步骤中的 Shell/SQL 指令，一旦命中毁灭性删库删根、格式化磁盘、
 * Fork 炸弹、反弹 Shell 或强制关机指令，立即一票否决 BLOCK 并短路终止责任链！
 */
@Component
public class CommandBlacklistPolicyHandler implements ReleasePolicyHandler {

    private record Rule(String ruleName, Pattern pattern) {
    }

    private static final List<Rule> BLACKLIST_RULES = List.of(
            new Rule("递归强制删除根目录/通配符 (rm -rf /)",
                    Pattern.compile("(?i)\\brm\\s+(-[a-zA-Z]*r[a-zA-Z]*f[a-zA-Z]*|-[a-zA-Z]*f[a-zA-Z]*r[a-zA-Z]*|--recursive)\\s+(/(\\s|$|\\*)|\\*|~|--no-preserve-root)")),
            new Rule("Windows 高危格式化或删除系统盘指令",
                    Pattern.compile("(?i)(\\bformat\\s+[a-z]:|\\brd\\s+/s\\s+/q\\s+[a-z]:\\\\(\\s|$|windows)|\\bdel\\s+/[fqs].*[a-z]:\\\\windows)")),
            new Rule("磁盘低格或裸设备覆写 (mkfs / dd of=/dev/)",
                    Pattern.compile("(?i)(\\bmkfs(\\.[a-z0-9]+)?\\b|\\bdd\\s+if=.*\\bof=/dev/(sd|nvme|vd|hd|disk))")),
            new Rule("宿主机重启或关机指令 (shutdown / reboot / poweroff)",
                    Pattern.compile("(?i)\\b(shutdown|reboot|poweroff|halt|init\\s+[06])\\b")),
            new Rule("高危删库/清空生产表 SQL (DROP DATABASE / TRUNCATE TABLE)",
                    Pattern.compile("(?i)\\b(DROP\\s+DATABASE|DROP\\s+SCHEMA|TRUNCATE\\s+TABLE)\\b")),
            new Rule("Fork 进程炸弹或反弹 Shell 特征",
                    Pattern.compile("(:\\(\\)\\s*\\{\\s*:\\s*\\|\\s*:|/dev/tcp/[0-9.]+/[0-9]+|\\bnc\\s+-e\\s+/bin/(ba)?sh)"))
    );

    @Override
    public int getOrder() {
        return 10;
    }

    @Override
    public String getPolicyCode() {
        return "CMD_BLACKLIST";
    }

    @Override
    public String getPolicyName() {
        return "高危命令安全红线";
    }

    @Override
    public void handle(PolicyContext context, PolicyChain chain) {
        long start = System.currentTimeMillis();
        List<StepConfigItem> steps = context.getSteps();

        for (int i = 0; i < steps.size(); i++) {
            StepConfigItem step = steps.get(i);
            String cmd = step.getCmd() != null ? step.getCmd() : "";
            for (Rule rule : BLACKLIST_RULES) {
                if (rule.pattern().matcher(cmd).find()) {
                    long cost = System.currentTimeMillis() - start;
                    String reason = String.format("步骤 #%d [%s] 命中高危安全红线【%s】，违规命令: %s",
                            i + 1, step.getName(), rule.ruleName(), cmd);
                    // 硬拦截：记录 BLOCK 且不调用 chain.proceed()，直接短路后续所有节点！
                    context.recordBlock(this, reason, cost);
                    return;
                }
            }
        }

        long cost = System.currentTimeMillis() - start;
        context.recordPass(this, "共扫描 " + steps.size() + " 个步骤命令，未命中高危红线规则", cost);
        chain.proceed(context);
    }
}
