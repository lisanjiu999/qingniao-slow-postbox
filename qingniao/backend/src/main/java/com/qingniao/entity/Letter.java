package com.qingniao.entity;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class Letter {
    private Long id;
    private Long studentId;
    private Long schoolId;
    private String contentRaw;
    private String contentMasked;
    private String imagePath;
    private String riskLevel;
    private Integer riskScore;
    private String riskEvidence;
    private String status;
    private Integer seniorOnly;
    private Long assignedVolunteerId;
    private LocalDateTime createdAt;
    private LocalDateTime repliedAt;
}