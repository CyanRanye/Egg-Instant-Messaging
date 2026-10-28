package com.im.pivot.mq;

/**
 * 通道在途消息达到上限时抛出的快速失败异常。
 *
 * <p>不写栈（writableStackTrace=false）：过载时这个异常每秒可能抛上万次，
 * 采集栈会自己把 CPU 打满，反而放大故障。</p>
 */
public class MqBusyException extends RuntimeException {

    private final MqChannel channel;
    private final long inFlight;
    private final int permits;

    public MqBusyException(MqChannel channel, long inFlight, int permits) {
        super("MQ 通道繁忙: " + channel.label() + " 在途 " + inFlight + "/" + permits, null, false, false);
        this.channel = channel;
        this.inFlight = inFlight;
        this.permits = permits;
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
}
