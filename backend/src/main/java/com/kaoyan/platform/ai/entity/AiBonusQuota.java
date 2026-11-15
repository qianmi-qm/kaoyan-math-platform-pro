package com.kaoyan.platform.ai.entity;

import java.time.LocalDateTime;
import lombok.Data;

/** 卡密兑换来的付费 AI 次数：不随周重置，用一次减一次。 */
@Data
public class AiBonusQuota {

    private Long userId;
    private Integer remaining;
    private LocalDateTime updatedAt;
}
