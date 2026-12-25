package com.qingniao.entity;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class Student {
    private Long id;
    private String anonymousCode;
    private String nickname;
    private Long schoolId;
    private String gradeBand;
    private String localName;
    private LocalDateTime createdAt;
}