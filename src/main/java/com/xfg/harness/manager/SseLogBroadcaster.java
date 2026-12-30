package com.xfg.harness.manager;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 基于 Spring MVC 原生 SseEmitter 的实时构建日志广播中心 (Day 4 核心组件)
 *
 * 重点解决三个真实生产痛点：
 * 1. 晚订阅丢前几行日志：维护运行期内存日志缓冲 (activeLogBuffers)，浏览器晚 2 秒连上来也能先补齐前面已输出的日志，再无缝接上实时流；
 * 2. 客户端关网页断连报错：捕获 send() 的 IOException 自动剔除失效连接，绝不影响后台正在跑的构建线程；
 * 3. 防内存泄漏：流水线执行结束进入 finally 时统一 complete 并清空 Map 中的缓冲与连接列表。
 */
@Component
public class SseLogBroadcaster {

    private static final Logger log = LoggerFactory.getLogger(SseLogBroadcaster.class);

    /** SSE 连接最长保持时间：10 分钟 */
    private static final long SSE_TIMEOUT_MS = 10 * 60 * 1000L;

    /** runId -> 当前订阅该流水线实时日志的所有浏览器连接 */
    private final Map<Long, CopyOnWriteArrayList<SseEmitter>> activeEmitters = new ConcurrentHashMap<>();

    /** runId -> 当前正在运行的流水线已产生的日志行缓冲（运行结束后立即销毁释放内存） */
    private final Map<Long, List<String>> activeLogBuffers = new ConcurrentHashMap<>();

    /**
     * 流水线投递启动时初始化运行期缓冲区
     */
    public void initRun(Long runId) {
        activeLogBuffers.putIfAbsent(runId, Collections.synchronizedList(new ArrayList<>()));
        activeEmitters.putIfAbsent(runId, new CopyOnWriteArrayList<>());
    }

    /**
     * 判断某次运行是否仍在实时广播生命周期内
     */
    public boolean isRunActive(Long runId) {
        return activeLogBuffers.containsKey(runId);
    }

    /**
     * 浏览器订阅指定 runId 的实时日志流
     */
    public SseEmitter subscribe(Long runId) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        CopyOnWriteArrayList<SseEmitter> emitters =
                activeEmitters.computeIfAbsent(runId, k -> new CopyOnWriteArrayList<>());
        emitters.add(emitter);

        // 注册连接关闭、超时、异常时的自动清理回调
        Runnable cleanup = () -> removeEmitter(runId, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(() -> {
            cleanup.run();
            emitter.complete();
        });
        emitter.onError(ex -> cleanup.run());

        // 先把连接建立前已经产生的运行期缓冲日志一次性补发给当前浏览器
        List<String> bufferedLines = activeLogBuffers.get(runId);
        if (bufferedLines != null) {
            List<String> snapshot;
            synchronized (bufferedLines) {
                snapshot = new ArrayList<>(bufferedLines);
            }
            for (String line : snapshot) {
                if (!safeSend(emitter, "log", line)) {
                    cleanup.run();
                    return emitter;
                }
            }
        }

        // 如果补发期间该流水线刚好结束了，直接正常关闭连接
        if (!activeLogBuffers.containsKey(runId)) {
            removeEmitter(runId, emitter);
            emitter.complete();
        }
        return emitter;
    }

    /**
     * 实时广播单行控制台日志到所有正在观看的浏览器
     */
    public void broadcast(Long runId, String line) {
        List<String> buffer = activeLogBuffers.get(runId);
        if (buffer != null) {
            buffer.add(line);
        }

        CopyOnWriteArrayList<SseEmitter> emitters = activeEmitters.get(runId);
        if (emitters == null || emitters.isEmpty()) {
            return;
        }

        for (SseEmitter emitter : emitters) {
            if (!safeSend(emitter, "log", line)) {
                emitters.remove(emitter);
            }
        }
    }

    /**
     * 流水线结束时发送结束事件，主动完成所有 SSE 连接并释放内存缓冲
     */
    public void completeRun(Long runId, String finalStatus) {
        CopyOnWriteArrayList<SseEmitter> emitters = activeEmitters.remove(runId);
        activeLogBuffers.remove(runId);

        if (emitters != null) {
            for (SseEmitter emitter : emitters) {
                safeSend(emitter, "done", finalStatus);
                try {
                    emitter.complete();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /**
     * 针对已经结束的历史构建记录，一次性回放数据库日志并立即关闭 SSE 流
     */
    public SseEmitter replayHistoryLines(List<String> historyLines, String finalStatus) {
        SseEmitter emitter = new SseEmitter(30_000L);
        for (String line : historyLines) {
            if (!safeSend(emitter, "log", line)) {
                return emitter;
            }
        }
        safeSend(emitter, "done", finalStatus);
        emitter.complete();
        return emitter;
    }

    private static final MediaType UTF8_TEXT = new MediaType("text", "plain", StandardCharsets.UTF_8);

    private boolean safeSend(SseEmitter emitter, String eventName, String data) {
        try {
            emitter.send(SseEmitter.event().name(eventName).data(data, UTF8_TEXT));
            return true;
        } catch (IOException | IllegalStateException e) {
            log.debug("SSE 客户端连接已断开，移除订阅: {}", e.getMessage());
            return false;
        }
    }

    private void removeEmitter(Long runId, SseEmitter emitter) {
        CopyOnWriteArrayList<SseEmitter> emitters = activeEmitters.get(runId);
        if (emitters != null) {
            emitters.remove(emitter);
        }
    }
}
