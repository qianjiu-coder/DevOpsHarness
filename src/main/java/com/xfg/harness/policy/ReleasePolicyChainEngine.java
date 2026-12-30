package com.xfg.harness.policy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;

/**
 * 责任链发布策略门禁调度引擎
 *
 * 自动收集 Spring 容器中全部 ReleasePolicyHandler 实现类并按 getOrder() 升序组装成责任链。
 */
@Component
public class ReleasePolicyChainEngine {

    private static final Logger log = LoggerFactory.getLogger(ReleasePolicyChainEngine.class);

    private final List<ReleasePolicyHandler> orderedHandlers;

    public ReleasePolicyChainEngine(List<ReleasePolicyHandler> handlers) {
        this.orderedHandlers = handlers.stream()
                .sorted(Comparator.comparingInt(ReleasePolicyHandler::getOrder))
                .toList();
        log.info("[责任链发布门禁初始化] 已按序挂载 {} 道策略门禁: {}",
                orderedHandlers.size(),
                orderedHandlers.stream()
                        .map(h -> h.getOrder() + ":" + h.getPolicyCode())
                        .toList());
    }

    public PolicyContext evaluate(PolicyContext context) {
        new IndexedPolicyChain(orderedHandlers, 0).proceed(context);
        return context;
    }

    public List<ReleasePolicyHandler> getOrderedHandlers() {
        return orderedHandlers;
    }

    private static class IndexedPolicyChain implements PolicyChain {
        private final List<ReleasePolicyHandler> handlers;
        private final int currentIndex;

        private IndexedPolicyChain(List<ReleasePolicyHandler> handlers, int currentIndex) {
            this.handlers = handlers;
            this.currentIndex = currentIndex;
        }

        @Override
        public void proceed(PolicyContext context) {
            if (currentIndex >= handlers.size()) {
                return;
            }
            ReleasePolicyHandler nextHandler = handlers.get(currentIndex);
            nextHandler.handle(context, new IndexedPolicyChain(handlers, currentIndex + 1));
        }
    }
}
