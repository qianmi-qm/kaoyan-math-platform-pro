package com.kaoyan.platform.ai.dto;

import lombok.Data;

@Data
public class GenerateCodesRequest {

    /** 生成几张，默认 1 张 */
    private int count = 1;
    /** 每张码兑几次 AI 额度，默认 10 次 = 1 元档 */
    private int times = 10;
}
