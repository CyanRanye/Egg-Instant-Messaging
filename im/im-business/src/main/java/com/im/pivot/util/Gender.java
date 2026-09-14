package com.im.pivot.util;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum Gender {
    MALE("男"),
    FEMALE("女"),
    SECRET("保密");

    private final String displayName;
}
