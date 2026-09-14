package com.im.pivot.config;

import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.remoting.RPCHook;
import org.apache.rocketmq.tools.admin.DefaultMQAdminExt;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * RocketMQ 启动检测组件
 * 用于在应用启动时检查 RocketMQ 连接状态
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "rocketmq.startup-check.enabled", havingValue = "true", matchIfMissing = true)
public class RocketMQStartupChecker implements ApplicationRunner {
    @Value("${rocketmq.name-server}")
    private String nameServerAddr;
    @Value("${rocketmq.startup-check.timeout-millis:5000}")
    private long timeoutMillis;

    @Override
    public void run(ApplicationArguments args) {
        log.info("正在检测 RocketMQ 连接状态... namesrv={}, timeout={}ms", nameServerAddr, timeoutMillis);

        DefaultMQAdminExt admin = new DefaultMQAdminExt((RPCHook) null);
        admin.setNamesrvAddr(nameServerAddr);
        admin.setAdminExtGroup("startup-check-group");
        admin.setInstanceName("startup-check-" + System.currentTimeMillis());

        try {
            admin.start();

            admin.fetchAllTopicList();
            log.info("RocketMQ 连接成功 | namesrv={}", nameServerAddr);
        } catch (Exception e) {
            log.error("");
            log.error("==============================================");
            log.error("  RocketMQ 启动检测失败");
            log.error("  NameServer: {}", nameServerAddr);
            log.error("  错误原因: {}", e.getMessage());
            log.error("==============================================");
            log.error("");
            log.error("请按以下步骤排查:");
            log.error("  1. 确认 RocketMQ NameServer 已启动:   start mqnamesrv.cmd");
            log.error("  2. 确认 NameServer 地址配置正确:     rocketmq.name-server={}", nameServerAddr);
            log.error("  3. 确认端口可访问:                   telnet {} 9876", nameServerAddr.replace(":9876", ""));
            log.error("  4. 若无需启动检测, 可配置关闭:       rocketmq.startup-check.enabled=false");
            log.error("");

            throw new IllegalStateException(
                    "RocketMQ 连接失败: " + e.getMessage() +
                            " (namesrv=" + nameServerAddr + ")", e);
        } finally {
            try {
                admin.shutdown();
            } catch (Exception ignored) {
            }
        }
    }
}