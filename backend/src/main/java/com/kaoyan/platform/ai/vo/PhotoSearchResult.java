package com.kaoyan.platform.ai.vo;

import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PhotoSearchResult {

    private boolean recognized;
    private String content;
    private List<String> options;
    private String answer;
    private List<String> steps;
    private List<String> knowledgePoints;
    private double confidence;
    private List<String> warnings;
    private String model;
    private Long recordId;
    private boolean favorite;
    /** 向量查重命中的题库题目 id；未启用向量或未命中时为 null */
    private Long matchedQuestionId;
    /** 命中题目的综合相似度，未命中为 null */
    private Double matchScore;
}
