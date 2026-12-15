package com.kaoyan.platform.ai.vo;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 「我的题库」拍照识别的结构化结果：只有题目本体，没有解析。
 * analysis 刻意不在这里出现，避免上游模型产出的解题文字混进用户题库。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class QuestionExtractResult {

    private Integer type;
    private String content;
    private List<String> options;
    private String answer;
    private Integer difficulty;
    private List<String> knowledgePoints;
}
