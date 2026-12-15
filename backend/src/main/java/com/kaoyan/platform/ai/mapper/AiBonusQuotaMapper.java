package com.kaoyan.platform.ai.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AiBonusQuotaMapper {

    /** 没有记录时返回 null，调用方按 0 处理 */
    Integer selectRemaining(@Param("userId") Long userId);

    int addTimes(@Param("userId") Long userId, @Param("times") int times);

    /** 原子扣一次：remaining &gt; 0 写进 WHERE，返回 0 表示已用完 */
    int tryConsume(@Param("userId") Long userId);

    int refund(@Param("userId") Long userId);
}
