package org.example.salesreportagent.controller;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 最小示例接口：验证工程可以启动并对外提供 HTTP 服务。
 * <p>后续的任务、导入、报表等接口也放在本包。</p>
 */
@RestController
@RequestMapping("/api")
public class HelloController {

    @GetMapping("/hello")
    public Map<String, String> hello() {
        return Map.of("message", "hello world");
    }
}
