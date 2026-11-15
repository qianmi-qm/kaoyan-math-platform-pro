package com.kaoyan.platform.ai.mapper;

import com.kaoyan.platform.ai.entity.AiUsage;
import java.time.LocalDate;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AiUsageMapper {

    /**
     * 确保 (user_id, usage_date) 计数行存在，初始 count=0。
     * 注意 usage_date 存的是**本周周一**的日期（免费额度按自然周计），不是调用当天。
     */
    int ensureRow(@Param("userId") Long userId, @Param("date") LocalDate date);

    /**
     * 原子占一次配额：把 count &lt; limit 写进 WHERE，
     * 返回 1 表示扣减成功，返回 0 表示当天已达上限。
     */
    int tryConsume(@Param("userId") Long userId,
                   @Param("date") LocalDate date,
                   @Param("limit") int limit);

    AiUsage selectByUserAndDate(@Param("userId") Long userId,
                                @Param("date") LocalDate date);

    int addTokens(@Param("userId") Long userId,
                  @Param("date") LocalDate date,
                  @Param("tokens") int tokens);

    int refund(@Param("userId") Long userId, @Param("date") LocalDate date);
}
