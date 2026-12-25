package com.qingniao.entity;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class MemoryCard {
    private Long id;
    private Long studentId;
    private String weather;
    private String summaryText;
    private String keyEvents;
    private String protectiveFactors;
    private LocalDateTime updatedAt;
}