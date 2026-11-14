package com.kaoyan.platform.review.vo;

import java.util.List;
import lombok.Data;

@Data
public class ReviewStatsVO {

    private long activeTotal;
    private long dueToday;
    /** 今日到期总数超出「今日清单」单次上限（200 条）的剩余数量 */
    private long dueRemaining;
    private long completedTotal;
    private List<StageCount> byStage;

    @Data
    public static class StageCount {
        private int stage;
        private long count;
    }
}
