package com.im.pivot.model;

import lombok.Data;

/**
 * WebSocket 消息基类，为各类下行帧提供 {@code type} 字段。
 *
 * <p>独立成文件且为 public：此前它与 {@link ChatRoom} 同处一个源文件、且是包级私有，
 * 其 class 产物依附于 {@code ChatRoom.java} 的编译状态，增量编译容易漏生成，
 * 表现为运行时 {@code NoClassDefFoundError: com/im/pivot/model/RoomListMessage}。
 * 同时 public 子类继承包级私有父类时，跨包反射访问也容易触发同类问题。</p>
 */
@Data
public class BaseMessage {
    protected String type;
}
