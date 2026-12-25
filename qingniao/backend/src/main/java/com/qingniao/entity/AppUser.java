package com.qingniao.entity;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class AppUser {
    private Long id;
    private String username;
    private String passwordSha256;
    private String role;
    private String displayName;
    private Long schoolId;
    private String teamName;
    private Integer lettersReplied;
    private String badges;
    private String certNo;
    private LocalDateTime createdAt;
}