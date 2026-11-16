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
 * 公共题讲解共享缓存表。
 *
 * <p>为什么单独建表而不是复用 ai_explanation：公共题库是固定内容，
 * 讲解与「谁问的、答错了什么」无关，所有用户应当命中同一份内容且不扣配额；
 * ai_explanation 带 user_id 唯一键，混用会让每个用户各存一份、白白多刷模型。
 *
 * <p>answer_hash 保留在唯一键里是为了与用户级缓存结构对齐（该列默认 '',
 * 公共题统一用空串），将来若要按答案变体细分，不用改表。
 *
 * <p>MySQL 8 不支持 CREATE TABLE IF NOT EXISTS 之外的幂等 DDL，
 * 新库由 schema.sql 建好，老库在这里启动时补齐。
 */
@Slf4j
@Component
@Order(4)
public class PublicExplanationSchemaMigration implements ApplicationRunner {

    private final JdbcTemplate jdbc;

    public PublicExplanationSchemaMigration(DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    @Override
    public void run(ApplicationArguments args) {
        if (tableExists("ai_explanation_public")) {
            return;
        }
        try {
            jdbc.execute("""
                    CREATE TABLE ai_explanation_public (
                      id          BIGINT PRIMARY KEY AUTO_INCREMENT,
                      question_id BIGINT NOT NULL COMMENT '公共题 id（question.owner_id 为 NULL）',
                      answer_hash CHAR(64) NOT NULL DEFAULT '' COMMENT '与用户级缓存对齐；公共讲解统一为空串',
                      content     MEDIUMTEXT NOT NULL COMMENT '预生成的讲解全文',
                      model       VARCHAR(64) NULL COMMENT '生成所用模型名',
                      created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                      updated_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                      UNIQUE KEY uk_public_question_answer (question_id, answer_hash)
                    ) ENGINE = InnoDB COMMENT '公共题 AI 讲解共享缓存（所有用户免费命中）'
                    """);
            log.info("public-explanation migration: ai_explanation_public 已创建");
        } catch (DataAccessException e) {
            log.warn("public-explanation migration: 创建 ai_explanation_public 失败：{}", e.getMessage());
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
