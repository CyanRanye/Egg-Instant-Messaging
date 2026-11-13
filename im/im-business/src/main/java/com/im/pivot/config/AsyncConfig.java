package com.im.pivot.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import java.util.concurrent.Executor;

/**
 * 异步任务线程池：登录安全提醒等旁路任务，避免阻塞请求线程。
 */
@Configuration
@EnableAsync
public class AsyncConfig {

    @Bean(name = "loginAlertExecutor")
    public Executor loginAlertExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("login-alert-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(5);
        executor.initialize();
        return executor;
    }

    /**
     * 群聊小悠的生成线程池。
     *
     * <p>一次召唤要占用 3~10 秒的模型流式连接，绝不能跑在 WS 的 IO 线程上；
     * 并发上限压到 4 是故意的——每个任务同时占着一条 ARK 连接，
     * 队列排满时宁可让用户多等一会儿（召唤本来就是「等一句回复」的交互），
     * 也不要把下游打满导致整群卡住。</p>
     *
     * <p>队列用 200 而不是无限：满了会走 AbortPolicy 直接抛，调用方在
     * {@code generateAsync} 里已经兜住异常并释放冷却，不会出现「永远在思考」。</p>
     */
    @Bean(name = "groupBotExecutor")
    public Executor groupBotExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(200);
        executor.setThreadNamePrefix("group-bot-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        executor.initialize();
        return executor;
    }
}
