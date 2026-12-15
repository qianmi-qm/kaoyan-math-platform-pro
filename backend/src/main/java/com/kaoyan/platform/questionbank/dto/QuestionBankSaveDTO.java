package com.kaoyan.platform.questionbank.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import lombok.Data;

/**
 * 自建题保存请求。
 *
 * <p>选项用 List 而不是 JSON 字符串：前端表单天然是数组，交给服务端统一序列化，
 * 避免前端拼 JSON 时漏转义或拼出非法结构。入库仍复用 question.options 的 JSON 列。
 */
@Data
public class QuestionBankSaveDTO {

    @NotNull(message = "题型不能为空（1单选 2填空 3大题）")
    @Min(1) @Max(3)
    private Integer type;

    @NotBlank(message = "题干不能为空")
    private String content;

    /** 仅单选题必填，至少 2 个选项 */
    private List<String> options;

    @NotBlank(message = "答案不能为空")
    private String answer;

    private String analysis;

    @NotNull(message = "难度不能为空（1易 2中 3难）")
    @Min(1) @Max(3)
    private Integer difficulty;

    /** 知识点可空：自建题不强制挂知识点，避免因为选不到合适的分类而无法保存 */
    private List<Long> kpIds;
}
