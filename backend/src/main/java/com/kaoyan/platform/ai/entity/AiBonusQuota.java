package com.kaoyan.platform.ai.entity;

import java.time.LocalDateTime;
import lombok.Data;

/** 兑换码（卡密）增加的扩展 AI 次数：不随周重置，用一次减一次。 */
@Data
public class AiBonusQuota {

    private Long userId;
    private Integer remaining;
    private LocalDateTime updatedAt;
}
