package com.kaoyan.platform.ai.mapper;

import com.kaoyan.platform.ai.entity.AiExplanation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AiExplanationMapper {

    AiExplanation selectByUserQuestionAndAnswer(@Param("userId") Long userId,
                                                @Param("questionId") Long questionId,
                                                @Param("answerHash") String answerHash);

    /** 同一用户同一题同一答案只保留一份讲解 */
    int upsert(AiExplanation explanation);

    /** 公共题共享讲解：题目 + 答案指纹唯一，所有用户命中同一份 */
    String selectPublicContent(@Param("questionId") Long questionId,
                               @Param("answerHash") String answerHash);

    /** 写入/覆盖公共题共享讲解（预热与首次生成成功时共用） */
    int upsertPublic(@Param("questionId") Long questionId,
                     @Param("answerHash") String answerHash,
                     @Param("content") String content,
                     @Param("model") String model);

    /** 题目内容/答案变更后清理该题的公共共享讲解缓存 */
    int deletePublicByQuestionId(@Param("questionId") Long questionId);

    /** 题目内容/答案变更后清理该题的用户级讲解缓存 */
    int deleteByQuestionId(@Param("questionId") Long questionId);
}
