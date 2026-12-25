package com.qingniao.entity;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class Reply {
    private Long id;
    private Long letterId;
    private Long volunteerId;
    private String content;
    private String imagePath;
    private String aiAnnotations;
    private Integer score;
    private Integer revisionCount;
    private String supervisorComment;
    private LocalDateTime createdAt;
}