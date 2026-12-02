package com.kaoyan.platform.ai.vo;

import java.time.LocalDate;
import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class AiQuotaVO {

    /** 本周周一：免费额度按自然周重置，跨过这个日期就重新计数 */
    private LocalDate weekStart;
    /** 每周免费次数上限 */
    private int limit;
    /** 本周已用掉的免费次数 */
    private int used;
    /** 本周免费剩余 */
    private int remaining;
    /** 卡密兑换来、还没用完的次数（不随周重置） */
    private int bonusRemaining;
    /** 拍照识图每日上限（独立于每周讲解配额） */
    private int photoLimit;
    /** 今日已用的识图次数 */
    private int photoUsed;
    /** 今日剩余识图次数 */
    private int photoRemaining;
}
