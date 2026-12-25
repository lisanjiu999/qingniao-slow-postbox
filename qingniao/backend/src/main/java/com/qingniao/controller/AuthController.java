package com.qingniao.controller;

import com.qingniao.entity.AppUser;
import com.qingniao.service.AuthService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody Map<String, String> body) {
        Map<String, Object> result = authService.login(body.get("username"), body.get("password"));
        if (result == null) return ResponseEntity.status(401).body(Map.of("error", "用户名或密码错误"));
        return ResponseEntity.ok(result);
    }

    @GetMapping("/me")
    public Map<String, Object> me(@RequestAttribute("currentUser") AppUser user) {
        return AuthService.sanitize(user);
    }
}