package com.kaoyan.platform.ai.embedding;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 题目向量的存取。用 JdbcTemplate 而不是新增 MyBatis XML：
 * 只有 upsert / 全量查 / 按题查 三个动作，写 XML 的收益不如直接 SQL 清楚。
 */
@Repository
public class QuestionEmbeddingRepository {

    private final JdbcTemplate jdbc;

    public QuestionEmbeddingRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void upsert(Long questionId, String model, int dim, float[] vector, String contentHash) {
        jdbc.update("""
                INSERT INTO question_embedding (question_id, model, dim, vector, content_hash)
                VALUES (?, ?, ?, ?, ?) AS incoming
                ON DUPLICATE KEY UPDATE
                  dim = incoming.dim,
                  vector = incoming.vector,
                  content_hash = incoming.content_hash
                """, questionId, model, dim, toBytes(vector), contentHash);
    }

    public List<EmbeddingRow> selectAll(String model) {
        return jdbc.query("""
                SELECT question_id, dim, vector, content_hash
                FROM question_embedding WHERE model = ?
                """, this::mapRow, model);
    }

    public EmbeddingRow selectOne(Long questionId, String model) {
        List<EmbeddingRow> rows = jdbc.query("""
                SELECT question_id, dim, vector, content_hash
                FROM question_embedding WHERE question_id = ? AND model = ?
                """, this::mapRow, questionId, model);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public int deleteByQuestion(Long questionId, String model) {
        return jdbc.update("DELETE FROM question_embedding WHERE question_id = ? AND model = ?",
                questionId, model);
    }

    public long countAll(String model) {
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM question_embedding WHERE model = ?", Long.class, model);
        return count == null ? 0 : count;
    }

    /**
     * 重建索引用：分页取公共题。只取构向量必需的字段，
     * 不 join 知识点——重建和在线查询都必须用同一套文本构造，否则相似度不可比。
     */
    public List<PublicQuestionRow> selectPublicQuestions(int offset, int size) {
        return jdbc.query("""
                SELECT id, content, options FROM question
                WHERE owner_id IS NULL ORDER BY id LIMIT ? OFFSET ?
                """, (rs, i) -> new PublicQuestionRow(rs.getLong("id"),
                rs.getString("content"), rs.getString("options")), size, offset);
    }

    public record PublicQuestionRow(Long id, String content, String options) {
    }

    private EmbeddingRow mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new EmbeddingRow(rs.getLong("question_id"), rs.getInt("dim"),
                toFloats(rs.getBytes("vector")), rs.getString("content_hash"));
    }

    /** float32 小端拼接：4 字节一条，比 JSON 文本小且解析快 */
    static byte[] toBytes(float[] vector) {
        ByteBuffer buffer = ByteBuffer.allocate(vector.length * Float.BYTES)
                .order(ByteOrder.LITTLE_ENDIAN);
        for (float value : vector) {
            buffer.putFloat(value);
        }
        return buffer.array();
    }

    static float[] toFloats(byte[] bytes) {
        if (bytes == null || bytes.length < Float.BYTES) {
            return new float[0];
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        float[] vector = new float[bytes.length / Float.BYTES];
        for (int i = 0; i < vector.length; i++) {
            vector[i] = buffer.getFloat();
        }
        return vector;
    }

    public record EmbeddingRow(Long questionId, int dim, float[] vector, String contentHash) {
    }
}
