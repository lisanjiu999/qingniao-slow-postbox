package com.qingniao.service;

import com.qingniao.entity.AppUser;
import com.qingniao.mapper.AppUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final AppUserMapper userMapper;
    private final Map<String, Long> tokens = new ConcurrentHashMap<>();

    public Map<String, Object> login(String username, String password) {
        if (username == null || password == null) return null;
        AppUser user = userMapper.findByUsername(username.trim());
        if (user == null || !user.getPasswordSha256().equals(sha256(password))) {
            return null;
        }
        String token = UUID.randomUUID().toString().replace("-", "");
        tokens.put(token, user.getId());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("token", token);
        result.put("user", sanitize(user));
        return result;
    }

    public AppUser byToken(String token) {
        Long id = tokens.get(token);
        return id == null ? null : userMapper.findById(id);
    }

    public static Map<String, Object> sanitize(AppUser user) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", user.getId());
        m.put("username", user.getUsername());
        m.put("role", user.getRole());
        m.put("displayName", user.getDisplayName());
        m.put("schoolId", user.getSchoolId());
        m.put("teamName", user.getTeamName());
        m.put("lettersReplied", user.getLettersReplied());
        m.put("badges", com.qingniao.util.JsonUtil.readStringList(user.getBadges()));
        m.put("certNo", user.getCertNo());
        return m;
    }

    public static String sha256(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}