package com.kaoyan.platform.questionbank.vo;

import java.util.List;
import lombok.Data;

/**
 * 拍照识别出的题目草稿：不落库，用户确认/编辑后再调用保存接口。
 * 只包含结构化文本，不包含原图（隐私与磁盘考虑，原图只在识别时驻留内存）。
 */
@Data
public class QuestionDraftVO {

    private Integer type;
    private String content;
    private List<String> options;
    private String answer;
    private String analysis;
    private List<Long> kpIds;
    private Integer difficulty;
}
