package com.kaoyan.platform.ai.entity;

import java.time.LocalDateTime;
import lombok.Data;

/** 卡密：一次一码，兑换后把 times 次加到 ai_bonus_quota。 */
@Data
public class RedemptionCode {

    public static final int STATUS_UNUSED = 0;
    public static final int STATUS_USED = 1;

    private Long id;
    private String code;
    private Integer times;
    private Integer status;
    private Long redeemedBy;
    private LocalDateTime redeemedAt;
    private Long createdBy;
    private LocalDateTime createdAt;
}
