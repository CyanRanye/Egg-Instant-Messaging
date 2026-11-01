package com.im.pivot.service;

import com.im.pivot.config.ModelConfig;
import com.volcengine.ark.runtime.model.completion.chat.ChatCompletionChunk;
import com.volcengine.ark.runtime.model.completion.chat.ChatCompletionRequest;
import com.volcengine.ark.runtime.model.completion.chat.ChatMessage;
import com.volcengine.ark.runtime.service.ArkService;
import io.reactivex.Flowable;
import io.reactivex.processors.PublishProcessor;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Iterator;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * 火山方舟（ARK）流式调用客户端。
 *
 * <p>全项目唯一持有 {@link ArkService} 的地方，AI 对话与对话小助手都走这一层，
 * 避免每个业务各自 new 一个 ArkService 造成连接池与线程资源翻倍。</p>
 *
 * <p><b>为什么需要「取消」</b>：流式响应是「服务端持续生产、客户端持续消费」的长连接。
 * 用户关掉弹窗后前端会 {@code AbortController.abort()} 断掉 HTTP，但后端这条线程
 * 仍阻塞在 {@code iterator.hasNext()} 上，ARK 那边也还在计费生成。若不同步掐断，
 * 每一次「打开弹窗→看一眼→关掉」都会在服务端留下一条悬空的 ARK 订阅。
 * 因此这里做两件事：</p>
 * <ol>
 *   <li>每收到一块前检查 {@code cancelled}，一旦客户端已断开立即跳出循环；</li>
 *   <li>跳出后通过 {@code takeUntil(stopSignal)} 终止上游，让 RxJava 主动 dispose
 *       订阅、关闭到 ARK 的 HTTP 连接。</li>
 * </ol>
 * <p>另有看门狗线程每 200ms 巡检一次 {@code cancelled}：模型「思考中」尚未吐出
 * 第一个 token 时主线程阻塞在 {@code hasNext()}，只能靠外部信号把它拉回来。</p>
 */
@Slf4j
@Service
public class ArkStreamClient {

    /** 触发 takeUntil 的哨兵对象，无业务含义 */
    private static final Object STOP_SIGNAL = new Object();

    @Value("${ai.api-key}")
    private String apiKey;

    /**
     * 两个 chunk 之间的最长等待时间（RxJava timeout 是「间隔超时」而非总时长）。
     * 超过它说明 ARK 侧已经卡住，继续占着 Tomcat 线程没有意义。
     */
    @Value("${ai.timeout-seconds:60}")
    private long timeoutSeconds;

    private ArkService arkService;

    /** 模型注册表：模型清单与接入点都在库里，换模型不再需要改代码发版 */
    private final AiModelRegistry modelRegistry;

    /**
     * 看门狗线程池：只做「定时看一眼客户端是否还活着」，任务极轻，
     * 固定 2 个线程足够覆盖并发流式请求，不会因为每个请求新建 {@link Thread} 而失控。
     */
    private final ScheduledExecutorService watchdog = Executors.newScheduledThreadPool(2, r -> {
        Thread t = new Thread(r, "ark-cancel-watchdog");
        t.setDaemon(true);
        return t;
    });

    /**
     * 构造 Ark 流式客户端
     */
    public ArkStreamClient(AiModelRegistry modelRegistry) {
        this.modelRegistry = modelRegistry;
    }

    /**
     * 初始化 HTTP 客户端
     */
    @PostConstruct
    public void init() {
        arkService = ArkService.builder().apiKey(apiKey).build();
        /**
         * 启动时预热一次，便于在日志里立刻看出「模型表是不是空的 / 表是不是没建」
         */
        int count = modelRegistry.enabledModels().size();
        if (count == 0) {
            log.warn("[ARK] 模型表为空或不可用：通用对话与助手都会返回「模型不可用」，"
                    + "请检查 ai_model 表是否已建并存在启用记录");
        } else {
            log.info("[ARK] 已加载 {} 个可用模型: {}", count, modelRegistry.enabledKeys());
        }
    }

    /**
     * 按模型标识解析出接入点配置；不存在或已停用返回 null。
     * 归一化由 {@link AiModelRegistry} 统一处理，保证前端传参、库内存值、角色引用同一套规则。
     */
    public ModelConfig resolve(String model) {
        return modelRegistry.findEnabled(model)
                .map(entity -> new ModelConfig(entity.getEndpointId(), entity.getDisplayName()))
                .orElse(null);
    }

    /** 全部可用模型的标识，供管理端校验失败时提示可选值 */
    public List<String> modelKeys() {
        return modelRegistry.enabledKeys();
    }

    /**
     * 发起一次流式对话。
     *
     * @param config      模型配置
     * @param messages    完整消息列表（system 在前）
     * @param temperature 采样温度，null 用服务端默认
     * @param maxTokens   输出上限，null 用服务端默认
     * @param cancelled   客户端是否已断开；返回 true 时尽快终止
     * @param onDelta     每收到一段增量文本回调一次
     * @param onError     失败回调（参数为可直接展示给用户的文案）
     * @param onComplete  正常结束回调；被取消时不回调
     */
    public void stream(ModelConfig config,
                       List<ChatMessage> messages,
                       Double temperature,
                       Integer maxTokens,
                       BooleanSupplier cancelled,
                       Consumer<String> onDelta,
                       Consumer<String> onError,
                       Runnable onComplete) {

        if (cancelled.getAsBoolean()) {
            log.debug("[ARK] 请求发起前客户端已断开，直接放弃");
            return;
        }

        ChatCompletionRequest.Builder builder = ChatCompletionRequest.builder()
                .model(config.endpointId())
                .messages(messages)
                .stream(true);
        if (temperature != null) {
            builder.temperature(temperature);
        }
        if (maxTokens != null) {
            builder.maxTokens(maxTokens);
        }

        PublishProcessor<Object> stopSignal = PublishProcessor.create();
        AtomicBoolean cancelledOut = new AtomicBoolean(false);
        ScheduledFuture<?> ticker = null;

        try {
            Flowable<ChatCompletionChunk> flowable = arkService.streamChatCompletion(builder.build())
                    .timeout(timeoutSeconds, TimeUnit.SECONDS)
                    .takeUntil(stopSignal);

            /**
             * 看门狗：主线程卡在 hasNext() 时也能感知客户端断开
             */
            ticker = watchdog.scheduleWithFixedDelay(() -> {
                if (cancelled.getAsBoolean()) {
                    stopSignal.onNext(STOP_SIGNAL);
                }
            }, 200, 200, TimeUnit.MILLISECONDS);

            Iterator<ChatCompletionChunk> iterator = flowable.blockingIterable().iterator();
            while (true) {
                if (cancelled.getAsBoolean()) {
                    cancelledOut.set(true);
                    break;
                }
                if (!iterator.hasNext()) {
                    break;
                }
                ChatCompletionChunk chunk = iterator.next();
                if (chunk.getChoices() == null || chunk.getChoices().isEmpty()) {
                    continue;
                }
                ChatMessage delta = chunk.getChoices().get(0).getMessage();
                String content = delta == null ? null : delta.stringContent();
                if (content != null && !content.isEmpty()) {
                    onDelta.accept(content);
                }
            }

            if (!cancelledOut.get() && !cancelled.getAsBoolean()) {
                onComplete.run();
            } else {
                log.debug("[ARK] 流式输出被客户端中断，已释放上游订阅");
            }
        } catch (Exception e) {
            /**
             * 客户端主动断开时上游会以异常形式终止，这不是错误，不必打扰用户
             */
            if (cancelled.getAsBoolean()) {
                log.debug("[ARK] 客户端断开导致流终止: {}", e.toString());
            } else {
                log.warn("[ARK] 流式请求失败", e);
                onError.accept(friendlyError(e));
            }
        } finally {
            if (ticker != null) {
                ticker.cancel(false);
            }
            /**
             * 关键：无论正常结束还是异常，都通知 takeUntil 终止上游并 dispose 订阅
             */
            stopSignal.onNext(STOP_SIGNAL);
            stopSignal.onComplete();
        }
    }

    /** 把 SDK 异常翻译成用户能看懂的话，避免把堆栈里的英文直接丢给前端 */
    private String friendlyError(Exception e) {
        String msg = e.getMessage() == null ? "" : e.getMessage();
        if (msg.contains("timeout") || e instanceof java.util.concurrent.TimeoutException) {
            return "AI 响应超时，请稍后重试";
        }
        return "AI 服务暂时不可用，请稍后重试";
    }
}
