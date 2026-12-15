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
 * 自建题库迁移：给 question 增加 owner_id。
 *
 * <p>为什么只加一列：产品上自建题"只属于创建者"，没有公开/审核流转，
 * 因此不需要额外的可见范围状态列。owner_id 为 NULL 表示系统公共题
 * （管理员导入/录入），非 NULL 表示该用户的自建题。
 *
 * <p>MySQL 8 不支持 ADD COLUMN IF NOT EXISTS，老库启动时必须先查
 * information_schema 再决定是否执行 DDL，否则每次重启都会报错；
 * 新库由 schema.sql 直接建好，这里只是幂等兜底。
 */
@Slf4j
@Component
@Order(3)
public class QuestionOwnerSchemaMigration implements ApplicationRunner {

    private final JdbcTemplate jdbc;

    public QuestionOwnerSchemaMigration(DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!tableExists("question")) {
            log.warn("question 表不存在，跳过自建题库迁移（请先执行 schema.sql）");
            return;
        }
        if (!columnExists("question", "owner_id")) {
            try {
                jdbc.execute("ALTER TABLE question ADD COLUMN owner_id BIGINT NULL "
                        + "COMMENT '自建题创建者；NULL 表示系统公共题' AFTER difficulty");
                log.info("question-bank migration: question.owner_id 已添加");
            } catch (DataAccessException e) {
                log.warn("question-bank migration: 添加 owner_id 失败（可能已存在）：{}", e.getMessage());
            }
        }
        // 练习选题会同时按 owner_id 过滤，列表页按 owner_id 排序/分页，单独索引即可。
        if (!indexExists("question", "idx_question_owner")) {
            try {
                jdbc.execute("ALTER TABLE question ADD INDEX idx_question_owner (owner_id)");
                log.info("question-bank migration: question.idx_question_owner 已添加");
            } catch (DataAccessException e) {
                log.warn("question-bank migration: 添加 idx_question_owner 失败（可能已存在）：{}",
                        e.getMessage());
            }
        }
    }

    private boolean tableExists(String table) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.tables
                WHERE table_schema = DATABASE() AND table_name = ?
                """, Integer.class, table);
        return count != null && count > 0;
    }

    private boolean columnExists(String table, String column) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.columns
                WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ?
                """, Integer.class, table, column);
        return count != null && count > 0;
    }

    private boolean indexExists(String table, String index) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.statistics
                WHERE table_schema = DATABASE() AND table_name = ? AND index_name = ?
                """, Integer.class, table, index);
        return count != null && count > 0;
    }
}
