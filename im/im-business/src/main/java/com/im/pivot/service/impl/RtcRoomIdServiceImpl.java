package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.im.pivot.config.RtcProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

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
@Slf4j
@Service
@RequiredArgsConstructor
public class RtcRoomIdServiceImpl implements RtcRoomIdService {

    private static final String KEY_ID = "rtc:room:id:%s:%s";
    private static final String KEY_ROOM_KEY = "rtc:room:key:%s:%s";
    private static final String KEY_SEQ = "rtc:room:seq:%s";
    /** TRTC roomId 上限 */
    private static final long MAX_ROOM_ID = 4_294_967_294L;

    private final StringRedisTemplate redis;
    private final RtcProperties rtcProperties;

    /** 把业务房间标识解析成 TRTC 数字房间号（幂等）。 */
    @Override
    public long resolve(String scene, String roomKey) {
        String normalizedScene = normalizeScene(scene);
        String normalizedKey = (roomKey == null || roomKey.isBlank()) ? "default" : roomKey.trim();

        String idKey = String.format(KEY_ID, normalizedScene, normalizedKey);
        String cached = redis.opsForValue().get(idKey);
        if (cached != null) {
            return Long.parseLong(cached);
        }

        // 旧 Nacos 配置可能只配了 live/call/voiceroom 三个号段（没有 remote）：
        // 这里给 remote 一个固定兜底基址，避免回落到 1_000_000 这个通用号段与其它场景撞号。
        long base = rtcProperties.getRoomIdBase().getOrDefault(normalizedScene,
                "remote".equals(normalizedScene) ? 400_000_000L : 1_000_000L);
        Long seq = redis.opsForValue().increment(String.format(KEY_SEQ, normalizedScene));
        if (seq == null) {
            throw new IllegalStateException("TRTC 房间号分配失败：Redis INCR 无返回，scene=" + normalizedScene);
        }

        long roomId = base + seq;
        if (roomId > MAX_ROOM_ID) {
            throw new IllegalStateException("TRTC 房间号超出 uint32 范围：" + roomId
                    + "，请上调 im.rtc.room-id-base." + normalizedScene);
        }

        String idValue = String.valueOf(roomId);
        Boolean created = redis.opsForValue().setIfAbsent(idKey, idValue);
        if (Boolean.FALSE.equals(created)) {
            /**
             * 并发抢占，以先写入者为准
             */
            String winner = redis.opsForValue().get(idKey);
            return winner == null ? roomId : Long.parseLong(winner);
        }

        redis.opsForValue().set(String.format(KEY_ROOM_KEY, normalizedScene, idValue), normalizedKey);
        log.info("[rtc] 分配 TRTC 房间号 scene={} roomKey={} roomId={}", normalizedScene, normalizedKey, roomId);
        return roomId;
    }

    /** 回调/日志里用数字房间号反查业务房间标识，查不到返回 null。 */
    @Override
    public String toRoomKey(String scene, long roomId) {
        return redis.opsForValue().get(
                String.format(KEY_ROOM_KEY, normalizeScene(scene), String.valueOf(roomId)));
    }

    /** 白名单收敛，防止外部传入任意 scene 撑爆号段 */
    private String normalizeScene(String scene) {
        if (scene == null) {
            return "call";
        }
        return switch (scene.toLowerCase()) {
            case "live" -> "live";
            case "voiceroom" -> "voiceroom";
            case "remote" -> "remote";   // 远程控屏独占号段，避免与通话串房
            default -> "call";
        };
    }
}
