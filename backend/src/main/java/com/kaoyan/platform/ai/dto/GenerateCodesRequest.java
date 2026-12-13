package com.kaoyan.platform.ai.dto;

import lombok.Data;

@Data
public class GenerateCodesRequest {

    /** 生成几张，默认 1 张 */
    private int count = 1;
    /** 每张码增加的 AI 扩展次数，默认 10 次 */
    private int times = 10;
}
