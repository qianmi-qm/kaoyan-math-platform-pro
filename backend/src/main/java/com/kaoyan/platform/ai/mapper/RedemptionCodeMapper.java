package com.kaoyan.platform.ai.mapper;

import com.kaoyan.platform.ai.entity.RedemptionCode;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface RedemptionCodeMapper {

    /** 撞码时返回 0（INSERT IGNORE），调用方重新生成 */
    int insertIgnore(@Param("code") String code,
                     @Param("times") int times,
                     @Param("createdBy") Long createdBy);

    RedemptionCode selectByCode(@Param("code") String code);

    /** 条件更新：只有未使用的码能被抢到，返回 1 表示抢码成功 */
    int markRedeemed(@Param("code") String code,
                     @Param("userId") Long userId,
                     @Param("at") LocalDateTime at);

    /** status 为 null 时查全部 */
    List<RedemptionCode> selectList(@Param("status") Integer status,
                                    @Param("limit") int limit);
}
