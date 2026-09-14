package com.im.pivot.controller;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * 路径欢迎控制器
 */
@Controller
public class WelcomeController {

    @GetMapping("/")
    public String redirectToLogin() {
        return "forward:/upexe";
    }
}
