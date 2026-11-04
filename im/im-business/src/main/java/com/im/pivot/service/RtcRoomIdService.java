package com.im.pivot.service;

import com.im.pivot.config.RtcProperties;

/**
 * TRTC 房间号映射
 *
 * <p>业务侧房间标识是字符串（房间名 / uuid），而 TRTC 的 roomId 必须是 uint32，
 * 这里做一层持久映射，保证同一个房间名每次拿到同一个数字房间号：
 *
 * <pre>
 *   rtc:room:id:{scene}:{roomKey}  ->  300000001     （字符串房间 -> 数字房间）
 *   rtc:room:key:{scene}:{roomId}  ->  {roomKey}     （回调/排查时反查）
 *   rtc:room:seq:{scene}           ->  自增序号
 * </pre>
 *
 * <p>各场景独立号段（见 {@link RtcProperties#getRoomIdBase()}），避免直播/通话/语音房撞号。
 *
 * <p>并发说明：极端情况下两个请求同时落同一个 roomKey，会各占一个序号，最终以先写入者为准
 * （setIfAbsent）。个人项目场景下只浪费一个序号，不影响正确性。
 */
public interface RtcRoomIdService {
    /**
     * 把业务房间标识解析成 TRTC 数字房间号（幂等）
     *
     * @param scene   live / call / voiceroom
     * @param roomKey 业务房间标识，为空时落到该场景的 default 房间
     */
    long resolve(String scene, String roomKey);

    /** 回调/日志里用数字房间号反查业务房间标识，查不到返回 null */
    String toRoomKey(String scene, long roomId);
}
