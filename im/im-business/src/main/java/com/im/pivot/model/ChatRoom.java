package com.im.pivot.model;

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

