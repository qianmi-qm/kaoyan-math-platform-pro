package com.kaoyan.platform.ai.vo;

import lombok.AllArgsConstructor;
import lombok.Data;

/** 公共题讲解预热结果：generated 成功、skipped 因开关/配置跳过、failed 生成失败 */
@Data
@AllArgsConstructor
public class PublicExplanationWarmupVO {

    private int generated;
    private int skipped;
    private int failed;
}
