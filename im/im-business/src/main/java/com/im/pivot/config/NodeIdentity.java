package com.im.pivot.config;

import jakarta.annotation.PostConstruct;
import lombok.Getter;
import org.springframework.stereotype.Component;
import java.util.UUID;

/**
 * 节点身份配置类
 */
@Component
public class NodeIdentity {

    /**
     * 节点身份标识
     */
    @Getter
    private String nodeId;

    /**
     * 初始化节点身份标识
     */
    @PostConstruct
    public void init() {
        this.nodeId = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }
}