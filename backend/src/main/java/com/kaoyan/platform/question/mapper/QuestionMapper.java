package com.kaoyan.platform.question.mapper;

import com.kaoyan.platform.question.entity.Question;
import java.util.ArrayList;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface QuestionMapper {

    /** 插入题目，主键回填到 question.id（XML 里配 useGeneratedKeys） */
    int insert(Question question);

    int update(Question question);

    int deleteQuestionKp(@Param("questionId") Long questionId);

    /** 删除题目本体（带 owner_id 条件，避免越权；调用方先删知识点关联） */
    int deleteById(@Param("id") Long id, @Param("ownerId") Long ownerId);

    /** 插入题目-知识点关联 */
    int insertQuestionKp(@Param("questionId") Long questionId, @Param("kpId") Long kpId);

    /** 我的题库分页：只查 owner_id = userId 的自建题 */
    List<Question> selectMine(@Param("userId") Long userId,
                              @Param("offset") int offset,
                              @Param("size") int size);

    /** 与 selectMine 同条件计数 */
    long countMine(@Param("userId") Long userId);

    /** 分页查询：kpId 为空查全部；按知识点查时需 join question_kp */
    List<Question> selectPage(@Param("kpId") Long kpId, @Param("offset") int offset, @Param("size") int size);

    /** 与 selectPage 同条件计数 */
    long countTotal(@Param("kpId") Long kpId);

    Question selectById(@Param("id") Long id);

    /** 批量查题（调用方保证 ids 非空） */
    List<Question> selectByIds(@Param("ids") List<Long> ids);

    /** 批量查题目-知识点关联（调用方保证 questionIds 非空） */
    List<QuestionKpRow> selectKpRowsByQuestionIds(@Param("questionIds") List<Long> questionIds);

    /** 导入幂等：按 content_hash 查重 */
    Question selectByContentHash(@Param("contentHash") String contentHash);

    /** 个人题库导入幂等：只在该用户自己的题里查重 */
    Question selectByOwnerAndContentHash(@Param("ownerId") Long ownerId,
                                         @Param("contentHash") String contentHash);

    List<Long> selectKpIds(@Param("questionId") Long questionId);

    /**
     * 随机抽题（练习模块用）：按知识点抽 n 道。
     *
     * <p>不再用 ORDER BY RAND()（题量上万后每次开练都是全表扫描 + 排序），改为：
     * <ol>
     *   <li>随机取一个 id 起点，按 id &gt;= 起点取 n 条（主键范围扫描）；</li>
     *   <li>不足 n 条（起点靠近表尾或 id 有空洞）时，从表头按 id 补一次，排除已抽中的 id。</li>
     * </ol>
     * 两次都按主键有序扫描，同一批次内不会重复；极端情况下（题量少于 n）才可能少于 n 条。
     */
    default List<Question> selectRandomByKp(@Param("kpId") Long kpId,
                                            @Param("userId") Long userId,
                                            @Param("n") int n) {
        if (n <= 0) {
            return List.of();
        }
        List<Question> picked = new ArrayList<>(selectRandomFromId(kpId, userId, n));
        if (picked.size() < n) {
            List<Long> excludeIds = picked.stream().map(Question::getId).toList();
            picked.addAll(selectRandomExcluding(kpId, userId, excludeIds, n - picked.size()));
        }
        return picked;
    }

    /** 随机起点之后按主键顺序取 n 条：userId 非空时额外包含该用户的自建题 */
    List<Question> selectRandomFromId(@Param("kpId") Long kpId,
                                      @Param("userId") Long userId,
                                      @Param("n") int n);

    /** 回绕补取：从头按 id 取 n 条，排除已抽中的题；可见范围同上 */
    List<Question> selectRandomExcluding(@Param("kpId") Long kpId,
                                         @Param("userId") Long userId,
                                         @Param("excludeIds") List<Long> excludeIds,
                                         @Param("n") int n);

    /** 错题重练：取该用户最近答错的题（记录天然归属本人，额外过滤防越权） */
    List<Question> selectWrongQuestions(@Param("userId") Long userId, @Param("n") int n);

    /**
     * 管理端预热用：公共题（owner_id IS NULL）中还没有共享讲解缓存的题。
     * 公共讲解统一用空 answer_hash，因此这里只判断该键是否存在。
     */
    List<Question> selectPublicWithoutExplanation(@Param("limit") int limit);
}
