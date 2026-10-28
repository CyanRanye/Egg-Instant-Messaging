package com.im.pivot.mq;

/**
 * 通道拒绝受理时抛出的快速失败异常。
 */
public class MqBusyException extends RuntimeException {

    /** 拒绝原因，决定客户端建议的重试间隔 */
    public enum Reason {
        /** 在途消息达到上限（broker 确认变慢） */
        IN_FLIGHT,
        /** 消费 lag 过高（下游落库追不上） */
        CONSUME_LAG
    }

    private final MqChannel channel;
    private final long inFlight;
    private final int permits;
    private final Reason reason;

    public MqBusyException(MqChannel channel, long inFlight, int permits, Reason reason) {
        super("MQ 通道繁忙: " + channel.label() + " reason=" + reason
                + " 在途 " + inFlight + "/" + permits, null, false, false);
        this.channel = channel;
        this.inFlight = inFlight;
        this.permits = permits;
        this.reason = reason;
    }

    public MqChannel getChannel() {
        return channel;
    }

    public long getInFlight() {
        return inFlight;
    }

    public int getPermits() {
        return permits;
    }

    public Reason getReason() {
        return reason;
    }

    /**
     * 建议客户端等待多久再重试。
     * lag 背压是下游积压，恢复慢，等久一点，避免客户端形成重试风暴。
     */
    public int suggestedRetryAfterMs() {
        return reason == Reason.CONSUME_LAG ? 2000 : 500;
    }
}
