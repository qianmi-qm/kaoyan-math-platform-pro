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
 * v4 配额迁移：卡密兑换所需的两张表。
 * 新库由 schema.sql 建好，老库在这里幂等补齐，不需要手工执行 SQL。
 */
@Slf4j
@Component
@Order(2)
public class QuotaSchemaMigration implements ApplicationRunner {

    private final JdbcTemplate jdbc;

    public QuotaSchemaMigration(DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!tableExists("ai_usage")) {
            log.warn("ai_usage 不存在，跳过 v4 quota migration（请先执行 schema.sql）");
            return;
        }
        createTable("ai_bonus_quota", """
                CREATE TABLE ai_bonus_quota (
                  user_id    BIGINT PRIMARY KEY COMMENT '用户 id，一人一行',
                  remaining  INT NOT NULL DEFAULT 0 COMMENT '卡密兑换来、尚未用完的 AI 次数',
                  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
                ) ENGINE = InnoDB COMMENT 'AI 扩展次数余额（兑换码兑换）'
                """);
        createTable("redemption_code", """
                CREATE TABLE redemption_code (
                  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
                  code        VARCHAR(32) NOT NULL COMMENT '去掉分隔符的卡密（大写）',
                  times       INT NOT NULL DEFAULT 10 COMMENT '兑换后增加的 AI 次数',
                  status      TINYINT NOT NULL DEFAULT 0 COMMENT '0 未使用 / 1 已使用',
                  redeemed_by BIGINT NULL COMMENT '兑换人',
                  redeemed_at DATETIME NULL COMMENT '兑换时间',
                  created_by  BIGINT NULL COMMENT '生成人（管理员）',
                  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
                  UNIQUE KEY uk_code (code),
                  KEY idx_status_id (status, id)
                ) ENGINE = InnoDB COMMENT 'AI 次数兑换码'
                """);
    }

    private void createTable(String table, String ddl) {
        if (tableExists(table)) {
            return;
        }
        try {
            jdbc.execute(ddl);
            log.info("v4 migration: {} 已创建", table);
        } catch (DataAccessException e) {
            log.warn("v4 migration: 创建 {} 失败：{}", table, e.getMessage());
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
