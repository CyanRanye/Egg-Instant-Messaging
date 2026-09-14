package com.im.pivot.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.io.Serializable;

/**
 * 跨节点消息模型
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CrossNodeMessage implements Serializable {

    private String senderNodeId;
    private String handlerType;
    private String targetUser;
    private String targetGroup;
    private String messagePayload;
}