package com.kaoyan.platform.review.entity;

import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

@Data
public class ReviewSchedule {

    public static final int STATUS_ACTIVE = 0;
    public static final int STATUS_DONE = 1;

    private Long id;
    private Long userId;
    private Long questionId;
    private Integer stage;           // 当前周期下标 0~4（DSR 下仅用于统计展示）
    private LocalDate nextReviewDate;
    private Integer status;          // 0待复习 1已完成
    private LocalDateTime completedAt;
    private Double difficulty;       // DSR 难度 1~10，null 表示存量数据尚未迁移
    private Double stability;        // DSR 记忆稳定度（天），null 表示存量数据尚未迁移
    private LocalDate lastReviewDate; // 上次复习日，用于计算保留率
}
