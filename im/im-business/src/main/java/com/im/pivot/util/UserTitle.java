package com.im.pivot.util;

/**
 * 用户头衔枚举
 * 头衔与用户等级(1-10)一一对应,等级由注册时间计算(每3个月升一级)。
 * 每个头衔都有特定的颜色,颜色范围从绿(Lv.1)渐变到红(Lv.10)。
 */
public enum UserTitle {
    LV1(1, "初来乍到", "#43A047"),
    LV2(2, "小有名气", "#7CB342"),
    LV3(3, "渐入佳境", "#C0CA33"),
    LV4(4, "常驻居民", "#FDD835"),
    LV5(5, "资深住户", "#FFB300"),
    LV6(6, "老友记", "#FB8C00"),
    LV7(7, "时光见证者", "#F4511E"),
    LV8(8, "元老级", "#E53935"),
    LV9(9, "核心骨干", "#C62828"),
    LV10(10, "永恒灯塔", "#B71C1C");

    /** 对应等级 */
    private final int level;
    /** 头衔名称 */
    private final String displayName;
    /** 头衔颜色(十六进制) */
    private final String color;

    UserTitle(int level, String displayName, String color) {
        this.level = level;
        this.displayName = displayName;
        this.color = color;
    }

    public int getLevel() {
        return level;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getColor() {
        return color;
    }

    /**
     * 根据等级获取对应头衔,等级越界时自动收敛到 1-10 范围
     */
    public static UserTitle fromLevel(int level) {
        int clamped = Math.min(10, Math.max(1, level));
        for (UserTitle title : values()) {
            if (title.level == clamped) {
                return title;
            }
        }
        return LV1;
    }
}
