package com.qingniao.entity;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class CrisisCase {
    private Long id;
    private Long letterId;
    private Long studentId;
    private String riskLevel;
    private String status;
    private Long supervisorId;
    private String sopProgress;
    private Integer identityRevealed;
    private LocalDateTime triggeredAt;
    private LocalDateTime ackAt;
    private LocalDateTime resolvedAt;
    private String notes;
}