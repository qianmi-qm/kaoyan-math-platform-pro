package com.kaoyan.platform.questionbank.vo;

import java.time.LocalDateTime;
import java.util.List;
import lombok.Data;

/**
 * 我的题库条目：只返回本人数据，因此可以带答案与解析，方便直接回填编辑表单。
 */
@Data
public class OwnedQuestionVO {

    private Long id;
    private Integer type;
    private String content;
    /** JSON 数组字符串，与 QuestionVO.options 保持一致 */
    private String options;
    private String answer;
    private String analysis;
    private Integer difficulty;
    private List<Long> kpIds;
    private List<String> kpNames;
    private LocalDateTime createdAt;
}
