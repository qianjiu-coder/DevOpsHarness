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
 * 基于 Spring MVC 原生 SseEmitter 的实时构建日志广播中心 (Week 2 扩展审批挂起释放连接与断点历史衔接)
 *
 * 核心工程保障：
 * 1. 晚订阅补齐：维护运行期内存缓冲，浏览器晚连上来也能先补齐已输出日志，再无缝接上实时流；
 * 2. 审批挂起零连接泄漏：进入 WAITING_APPROVAL 时主动下发 paused 事件并优雅释放内存缓冲与 Servlet 长连接；
 * 3. 断点唤醒历史续接：人工批准恢复执行时，通过 initRunWithHistory 预装挂起前历史日志，保证控制台完整连贯。
 */
@Component
public class SseLogBroadcaster {

    private static final Logger log = LoggerFactory.getLogger(SseLogBroadcaster.class);

    private static final long SSE_TIMEOUT_MS = 10 * 60 * 1000L;
    private static final MediaType UTF8_TEXT = new MediaType("text", "plain", StandardCharsets.UTF_8);

    /** runId -> 当前订阅该流水线实时日志的所有浏览器连接 */
    private final Map<Long, CopyOnWriteArrayList<SseEmitter>> activeEmitters = new ConcurrentHashMap<>();

    /** runId -> 当前正在运行的流水线已产生的日志行缓冲（运行结束或挂起时立即销毁释放内存） */
    private final Map<Long, List<String>> activeLogBuffers = new ConcurrentHashMap<>();

    /**
     * 流水线投递启动时初始化运行期缓冲区
     */
    public void initRun(Long runId) {
        activeLogBuffers.putIfAbsent(runId, Collections.synchronizedList(new ArrayList<>()));
        activeEmitters.putIfAbsent(runId, new CopyOnWriteArrayList<>());
    }

    /**
     * 审批通过后从断点恢复执行时，预置挂起前的历史日志快照，保证新订阅端画面上下文完整
     */
    public void initRunWithHistory(Long runId, List<String> seedHistoryLines) {
        List<String> buffer = Collections.synchronizedList(new ArrayList<>());
        if (seedHistoryLines != null && !seedHistoryLines.isEmpty()) {
            buffer.addAll(seedHistoryLines);
        }
        activeLogBuffers.put(runId, buffer);
        activeEmitters.putIfAbsent(runId, new CopyOnWriteArrayList<>());
    }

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

        Runnable cleanup = () -> removeEmitter(runId, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(() -> {
            cleanup.run();
            emitter.complete();
        });
        emitter.onError(ex -> cleanup.run());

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
     * 流水线进入 WAITING_APPROVAL 人工挂起时：通知前端切换为审批挂起态，并立即释放内存缓冲与 Tomcat 长连接
     */
    public void pauseRun(Long runId, String pauseStatus) {
        closeAndDrainEmitters(runId, "paused", pauseStatus);
    }

    /**
     * 流水线终态结束时发送 done 事件，主动关闭所有 SSE 连接并释放内存缓冲
     */
    public void completeRun(Long runId, String finalStatus) {
        closeAndDrainEmitters(runId, "done", finalStatus);
    }

    /**
     * 针对当前处于 WAITING_APPROVAL 挂起状态的记录，一次性回放挂起前日志并发送 paused 事件
     */
    public SseEmitter replayPausedLines(List<String> historyLines, String pauseStatus) {
        return replayWithTerminalEvent(historyLines, "paused", pauseStatus);
    }

    /**
     * 针对已经终态结束的历史记录，一次性回放数据库日志并发送 done 事件
     */
    public SseEmitter replayHistoryLines(List<String> historyLines, String finalStatus) {
        return replayWithTerminalEvent(historyLines, "done", finalStatus);
    }

    private SseEmitter replayWithTerminalEvent(List<String> historyLines, String eventName, String statusPayload) {
        SseEmitter emitter = new SseEmitter(30_000L);
        for (String line : historyLines) {
            if (!safeSend(emitter, "log", line)) {
                return emitter;
            }
        }
        safeSend(emitter, eventName, statusPayload);
        emitter.complete();
        return emitter;
    }

    private void closeAndDrainEmitters(Long runId, String terminalEvent, String payload) {
        CopyOnWriteArrayList<SseEmitter> emitters = activeEmitters.remove(runId);
        activeLogBuffers.remove(runId);

        if (emitters != null) {
            for (SseEmitter emitter : emitters) {
                safeSend(emitter, terminalEvent, payload);
                try {
                    emitter.complete();
                } catch (Exception ignored) {
                }
            }
        }
    }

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
