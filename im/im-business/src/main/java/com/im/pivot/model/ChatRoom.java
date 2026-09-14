package com.im.pivot.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;
import java.util.HashSet;
import java.util.Set;

/**
 * 聊天房间模型
 */
@Data
public class ChatRoom {
    private String name;
    private Set<String> users = new HashSet<>();

    public ChatRoom(String name) {
        this.name = name;
    }

    public synchronized int getUserCount() {
        return users.size();
    }

    public void addUser(String username) {
        users.add(username);
    }

    public synchronized void removeUser(String username) {
        users.remove(username);
    }

    public void changeUsername(String oldUsername, String newUsername) {
        users.remove(oldUsername);
        users.add(newUsername);
    }
}

// 基础消息类
@Data
class BaseMessage {
    protected String type;
}

// WebRTC相关消息类
@Data
class RTCSessionDescription {
    private String type; // "offer" or "answer"
    private String sdp;
}


@Data
class RTCIceCandidate {
    private String candidate;
    private String sdpMid;
    private Integer sdpMLineIndex;
    private String usernameFragment;
    @JsonIgnoreProperties(ignoreUnknown = true)
    public RTCIceCandidate() {}
}

