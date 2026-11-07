package com.im.pivot.fanout;

import java.util.List;

/**
 * 合批帧的组帧工具。
 *
 * <p>合批帧长这样：</p>
 *
 * <pre>
 * {"type":"frame_batch","channel":"world","count":3,"items":[{...},{...},{...}]}
 * </pre>
 *
 * <p>{@code items} 里每一条都是原本要单独下发的完整消息体，客户端按 {@code items} 逐条
 * 走原有的单帧处理逻辑即可，不需要理解新的消息语义。</p>
 *
 * <p>组帧只做字符串拼接——payload 本身已经是序列化好的 JSON 对象，这里不再解析/反序列化，
 * 所以把 N 条合成一帧的成本就是一次字符串拷贝。</p>
 */
public final class FrameBatchCodec {

    private FrameBatchCodec() {
    }

    /**
     * 把一组合批帧体拼成一个 {@code frame_batch} 帧。
     *
     * @param channel  频道名，写进帧头便于客户端区分来源
     * @param payloads 已序列化的消息体，顺序即下发顺序，至少两条
     * @return 合批帧文本；任一条不是 JSON 对象时返回 {@code null}，调用方退回逐条发送
     */
    public static String build(String channel, List<String> payloads) {
        if (payloads == null || payloads.size() < 2) {
            return null;
        }
        StringBuilder sb = new StringBuilder(64 + payloads.size() * 512);
        sb.append("{\"type\":\"frame_batch\",\"channel\":\"").append(channel)
                .append("\",\"count\":").append(payloads.size()).append(",\"items\":[");
        for (int i = 0; i < payloads.size(); i++) {
            String payload = payloads.get(i);
            if (payload == null || payload.isEmpty() || payload.charAt(0) != '{') {
                return null;
            }
            if (i > 0) {
                sb.append(',');
            }
            sb.append(payload);
        }
        sb.append("]}");
        return sb.toString();
    }
}
