package com.kaoyan.platform.ai.vo;

import java.time.LocalDateTime;
import lombok.AllArgsConstructor;
import lombok.Data;

/** 后台卡密列表项：给管理员看谁在什么时候兑了哪张码 */
@Data
@AllArgsConstructor
public class RedemptionCodeVO {

    private String code;
    private Integer times;
    private Integer status;
    private Long redeemedBy;
    private LocalDateTime redeemedAt;
    private LocalDateTime createdAt;
}
