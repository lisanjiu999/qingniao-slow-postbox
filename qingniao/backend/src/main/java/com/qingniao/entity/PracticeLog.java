package com.qingniao.entity;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class PracticeLog {
    private Long id;
    private Long volunteerId;
    private Long letterId;
    private Double hours;
    private String kind;
    private LocalDateTime createdAt;
}