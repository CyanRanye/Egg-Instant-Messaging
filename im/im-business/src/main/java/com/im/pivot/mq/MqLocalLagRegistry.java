package com.im.pivot.mq;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * 消费端自报积压的登记处。
 *
 * <p>用途只有一个：{@code BROADCASTING} 消费组的位点写在消费端本地，broker 的消费统计
 * 反映不了它的进度（见 {@link MqChannel#brokerLagTrustworthy()}）。这类通道由消费者把
 * 「本地位点与队列最大位点的差值」登记进来，供 {@link MqSendGate} 做 lag 分档。</p>
 *
 * <p>语义约定：取值方法必须是非阻塞的，读的是消费者最近一次刷新的缓存值；
 * 消费者尚未启动或刷新失败时返回 {@code -1}（未知），由闸门按「放行」处理，
 * 与 broker 采集失败时 fail-open 的口径保持一致。</p>
 */
@Slf4j
@Component
public class MqLocalLagRegistry {

    private final Map<String, LongSupplier> suppliers = new ConcurrentHashMap<>();

    /** 登记某个消费组的积压取值方法（重复登记以最后一次为准） */
    public void register(String consumerGroup, LongSupplier supplier) {
        if (consumerGroup == null || consumerGroup.isBlank() || supplier == null) {
            return;
        }
        suppliers.put(consumerGroup, supplier);
        log.info("消费积压改由消费端自报: group={}", consumerGroup);
    }

    /** 消费者停机时注销，避免闸门继续读到一个不再更新的旧值 */
    public void unregister(String consumerGroup) {
        if (consumerGroup == null) {
            return;
        }
        if (suppliers.remove(consumerGroup) != null) {
            log.info("消费端自报积压已注销: group={}", consumerGroup);
        }
    }

    /**
     * @return 该消费组当前的积压条数；{@code -1} 表示未知（未登记/尚未刷新）
     */
    public long lagOf(String consumerGroup) {
        LongSupplier supplier = suppliers.get(consumerGroup);
        if (supplier == null) {
            return -1L;
        }
        try {
            return supplier.getAsLong();
        } catch (RuntimeException e) {
            // 取值异常不能影响准入判定，按未知处理
            log.debug("读取消费端自报积压失败: group={}, error={}", consumerGroup, e.getMessage());
            return -1L;
        }
    }

    /** 是否已有通道登记（供监控端点判断数据来源是否就绪） */
    public boolean hasSource(String consumerGroup) {
        return suppliers.containsKey(consumerGroup);
    }
}
