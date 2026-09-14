package com.im.pivot;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableFeignClients(basePackages = "com.im.pivot.client")
public class ImApplication {
    private static final Logger log = LoggerFactory.getLogger(ImApplication.class);

    public static void main(String[] args) {
        SpringApplication.run(ImApplication.class, args);
        log.info("im-business 模块启动成功");
    }
}