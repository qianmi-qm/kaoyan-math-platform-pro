package com.kaoyan.platform.question.entity;

import java.time.LocalDateTime;
import lombok.Data;

@Data
public class Question {

    private Long id;
    private Integer type;          // 1单选 2填空 3大题
    private String content;        // 题干 LaTeX 原文
    private String options;        // JSON 数组字符串，如 ["A. ...","B. ..."]
    private String answer;
    private String analysis;       // 解析 LaTeX 原文
    private Integer difficulty;    // 1易 2中 3难
    private Long ownerId;          // NULL=系统公共题；非空=该用户的自建题
    private String contentHash;    // SHA-256(题干)，导入幂等；自建题带用户前缀
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
