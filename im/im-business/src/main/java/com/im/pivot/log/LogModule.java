package com.im.pivot.log;

/**
 * 可查看日志的模块。
 *
 * <p>三项信息一一对应：{@code dirName} 是 logback 在日志根目录下建的模块子目录，
 * {@code dataId} 是该模块在 Nacos 上读自己日志开关的配置标识。
 * 三者都写死在这里，接口只接受本枚举的 code，不接受前端拼路径。</p>
 */
public enum LogModule {

    /** 业务服务：日志开关读 Nacos 的 im */
    BUSINESS("im-business", "im", "业务服务"),

    /** 认证服务：日志开关读 Nacos 的 im-auth */
    AUTH("im-auth", "im-auth", "认证服务"),

    /** 网关：日志开关读 Nacos 的 im-gateway */
    GATEWAY("im-gateway", "im-gateway", "网关服务");

    private final String dirName;
    private final String dataId;
    private final String label;

    LogModule(String dirName, String dataId, String label) {
        this.dirName = dirName;
        this.dataId = dataId;
        this.label = label;
    }

    /** 日志根目录下的子目录名，如 im-business */
    public String dirName() {
        return dirName;
    }

    /** Nacos 上该模块自己的 dataId */
    public String dataId() {
        return dataId;
    }

    /** 控制台展示名 */
    public String label() {
        return label;
    }

    /**
     * 按模块 code 查（即 dirName），查不到返回 null。
     * 用它做白名单校验，避免把请求参数直接拼进文件路径。
     */
    public static LogModule ofCode(String code) {
        if (code == null) {
            return null;
        }
        for (LogModule module : values()) {
            if (module.dirName.equals(code)) {
                return module;
            }
        }
        return null;
    }
}
