package com.im.pivot.service;

import java.util.Map;

/**
 * 群聊机器人「小悠」的开启与召唤。
 *
 * <p>权限模型只有两条：<b>群主</b>能开/关，<b>群成员</b>能召唤。
 * 管理员不直接操作绑定，只控制角色本身；角色停用时全量绑定被置为未开启，
 * 群主重新开启时会再校验一次角色状态，因此「管理员停用后群主无法单方面开启」是天然成立的。</p>
 */
public interface GroupBotService {

    /**
     * 群机器人的可用状态（群设置页与召唤按钮的渲染依据）。
     *
     * <p>任何成员都能查：普通成员要靠它决定工具栏按钮显不显示，
     * 但只有群主会看到开关按钮。</p>
     */
    Map<String, Object> status(String username, Long groupId);

    /**
     * 群主开启（首次添加与管理员停用后重新开启是同一入口）。
     *
     * <p>校验顺序：群存在 → 是群主 → 角色处于启用 → 群人数达标。
     * 顺序不能乱：先判群主，避免非群主通过报错信息探到门槛配置。</p>
     */
    Map<String, Object> enable(String username, Long groupId);

    /** 群主移除。管理员停用时也允许移除，否则脏绑定无从清理 */
    Map<String, Object> remove(String username, Long groupId);

    /**
     * 召唤前的同步校验与冷却占位。
     *
     * <p>只做判断与占位，不调用模型：模型调用要 3~10 秒，必须交给异步线程，
     * 否则会卡住 WS 的 IO 线程。返回 accepted 后由调用方立刻回一帧「思考中」，
     * 再触发 {@link #generateAsync}。</p>
     */
    SummonVerdict summon(String username, Long groupId);

    /**
     * 生成并投递小悠的回复（异步执行）。
     *
     * <p>失败时释放冷却，让召唤者可以立刻重试；成功与否都不阻塞调用方。</p>
     */
    void generateAsync(Long groupId, String summonerUsername);

    /**
     * 释放冷却。
     *
     * <p>给「已受理但没能真正开始生成」的场景用：线程池队列满时任务根本没进方法体，
     * 里面的 finally 不会执行，不补这一下用户会被白锁一个冷却周期。</p>
     */
    void releaseSummonCooldown(Long groupId);

    /**
     * 召唤判定结果。
     *
     * @param accepted          是否受理
     * @param reason            拒绝原因码，供前端区分文案（BUSY 时可展示倒计时）
     * @param retryAfterSeconds 冷却剩余秒数，仅 BUSY 时有值
     */
    record SummonVerdict(boolean accepted, String reason, long retryAfterSeconds) {

        public static SummonVerdict allow() {
            return new SummonVerdict(true, null, 0);
        }

        public static SummonVerdict reject(String reason) {
            return new SummonVerdict(false, reason, 0);
        }

        public static SummonVerdict busy(long retryAfterSeconds) {
            return new SummonVerdict(false, "BUSY", Math.max(1, retryAfterSeconds));
        }
    }
}
