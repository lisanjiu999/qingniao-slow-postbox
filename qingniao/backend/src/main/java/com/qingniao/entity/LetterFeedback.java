package com.qingniao.entity;

import lombok.Data;
import java.time.LocalDateTime;

/** 孩子收到回信后的心情贴纸反馈（成效闭环） */
@Data
public class LetterFeedback {
    private Long id;
    private Long letterId;
    private Long studentId;
    /** SUNNY 心里亮了一点 / CLOUDY 有一点暖但仍想聊聊 / RAINY 读完还是有点难过 */
    private String mood;
    private String note;
    private Long createdBy;
    private LocalDateTime createdAt;
}
