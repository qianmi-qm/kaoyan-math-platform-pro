package com.kaoyan.platform.common.migration;

import javax.sql.DataSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 题目向量表：只存公共题库的 embedding。
 *
 * <p>为什么不引向量数据库：题库是千级规模，1024 维 float32 一条约 4KB，
 * 全量 1000 条也只有 4MB，进程内暴力点积远小于一次网络往返；
 * 引入 Milvus / Qdrant 会多一个中间件、多一份运维成本，收益为负。
 *
 * <p>vector 用 MEDIUMBLOB 存 float32 小端拼接，而不是 JSON / 逗号文本：
 * JSON 解析一条要几十微秒，全量加载会被放大到几百毫秒；二进制直接 ByteBuffer 转换。
 *
 * <p>content_hash 存题干+选项的 SHA-256：题目内容没变就跳过重复调 embedding，
 * 既省钱也让重建任务可增量执行。
 */
@Slf4j
@Component
@Order(5)
public class QuestionEmbeddingSchemaMigration implements ApplicationRunner {

    private final JdbcTemplate jdbc;

    public QuestionEmbeddingSchemaMigration(DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    @Override
    public void run(ApplicationArguments args) {
        if (tableExists("question_embedding")) {
            return;
        }
        try {
            jdbc.execute("""
                    CREATE TABLE question_embedding (
                      id           BIGINT PRIMARY KEY AUTO_INCREMENT,
                      question_id  BIGINT NOT NULL COMMENT '公共题 id（question.owner_id 为 NULL）',
                      model        VARCHAR(64) NOT NULL COMMENT 'embedding 模型名，换模型不会串味',
                      dim          INT NOT NULL COMMENT '向量维度，读取时校验，避免模型换维后静默错算',
                      vector       MEDIUMBLOB NOT NULL COMMENT 'float32 小端拼接，写入前已做 L2 归一化',
                      content_hash CHAR(64) NOT NULL COMMENT '题干+选项的 SHA-256，内容未变时跳过重算',
                      created_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                      UNIQUE KEY uk_question_model (question_id, model),
                      KEY idx_model (model)
                    ) ENGINE = InnoDB COMMENT '题目语义向量（仅公共题库，用户自建题不索引）'
                    """);
            log.info("embedding migration: question_embedding 已创建");
        } catch (DataAccessException e) {
            // 迁移失败不阻断启动：向量能力是可降级功能，similar() 会回退到原随机逻辑
            log.warn("embedding migration: 创建 question_embedding 失败：{}", e.getMessage());
        }
    }

    private boolean tableExists(String table) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.tables
                WHERE table_schema = DATABASE() AND table_name = ?
                """, Integer.class, table);
        return count != null && count > 0;
    }
}
