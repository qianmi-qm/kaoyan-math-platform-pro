package com.kaoyan.platform.ai.service;

import com.kaoyan.platform.ai.entity.RedemptionCode;
import com.kaoyan.platform.ai.mapper.AiBonusQuotaMapper;
import com.kaoyan.platform.ai.mapper.RedemptionCodeMapper;
import com.kaoyan.platform.ai.vo.AiQuotaVO;
import com.kaoyan.platform.ai.vo.RedemptionCodeVO;
import com.kaoyan.platform.common.exception.BusinessException;
import com.kaoyan.platform.common.result.ErrorCode;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 卡密兑换（第一期收款方案）：线下收款 → 管理员批量生成码 → 用户输入兑换。
 *
 * 不接支付网关、不碰资质，只解决"把收到的钱换成 AI 次数"这件事。
 * 后续接微信/支付宝时，订单表和这套发放逻辑可以复用，兑换接口退化成另一个入口。
 */
@Service
public class RedemptionCodeService {

    /**
     * 去掉容易看错的 I/O/0/1，剩 32 个字符。
     * 12 位 = 32^12 ≈ 1.15e18 种组合，暴力猜码不可行。
     */
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int CODE_LENGTH = 12;
    private static final int GROUP = 4;
    private static final int MAX_BATCH = 100;
    private static final int MAX_TIMES = 1000;
    private static final int MAX_LIST = 200;

    private final RedemptionCodeMapper codeMapper;
    private final AiBonusQuotaMapper bonusMapper;
    private final AiQuotaService quotaService;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public RedemptionCodeService(RedemptionCodeMapper codeMapper, AiBonusQuotaMapper bonusMapper,
                                 AiQuotaService quotaService, Clock clock) {
        this.codeMapper = codeMapper;
        this.bonusMapper = bonusMapper;
        this.quotaService = quotaService;
        this.clock = clock;
    }

    /**
     * 批量生成未使用的卡密，返回带分隔符的展示形式（DB 里存的是去掉分隔符的）。
     * 撞码概率极低，但仍然处理：INSERT IGNORE 返回 0 就重新生成一次。
     */
    @Transactional
    public List<String> generate(Long adminId, int count, int times) {
        if (count < 1 || count > MAX_BATCH) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "单次生成数量需在 1~" + MAX_BATCH + " 之间");
        }
        if (times < 1 || times > MAX_TIMES) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "每张卡密次数需在 1~" + MAX_TIMES + " 之间");
        }
        List<String> result = new ArrayList<>(count);
        int attempts = 0;
        while (result.size() < count) {
            // 撞码概率 ≈ 0，但保留上限避免真出问题时死循环
            if (++attempts > count * 5) {
                throw new BusinessException(ErrorCode.SYSTEM_ERROR, "生成卡密失败，请重试");
            }
            String code = randomCode();
            if (codeMapper.insertIgnore(code, times, adminId) == 1) {
                result.add(format(code));
            }
        }
        return result;
    }

    /**
     * 用户兑换。
     * 先条件更新（status=0 才更新成功）再加次数：并发兑换同一张码时只有一个事务能成功，
     * 另一个人拿到"已被使用"，不会出现一次付款变成两次额度。
     */
    @Transactional
    public AiQuotaVO redeem(Long userId, String rawCode) {
        String code = normalize(rawCode);
        if (code.length() != CODE_LENGTH) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "兑换码格式不正确，请检查后重试");
        }
        RedemptionCode found = codeMapper.selectByCode(code);
        if (found == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "兑换码不存在，请检查是否输错");
        }
        if (found.getStatus() != null && found.getStatus() != RedemptionCode.STATUS_UNUSED) {
            throw new BusinessException(ErrorCode.CONFLICT, "这张兑换码已经被使用过了");
        }
        if (codeMapper.markRedeemed(code, userId, LocalDateTime.now(clock)) == 0) {
            throw new BusinessException(ErrorCode.CONFLICT, "这张兑换码已经被使用过了");
        }
        bonusMapper.addTimes(userId, found.getTimes() == null ? 0 : found.getTimes());
        return quotaService.quota(userId);
    }

    public List<RedemptionCodeVO> list(Integer status, int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), MAX_LIST);
        return codeMapper.selectList(status, safeLimit).stream()
                .map(c -> new RedemptionCodeVO(format(c.getCode()), c.getTimes(), c.getStatus(),
                        c.getRedeemedBy(), c.getRedeemedAt(), c.getCreatedAt()))
                .toList();
    }

    /** 统一去掉分隔符、空格并转大写，用户手抄带不带横线都能兑 */
    static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
    }

    private String randomCode() {
        StringBuilder sb = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    private String format(String code) {
        if (code == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(code.length() + code.length() / GROUP);
        for (int i = 0; i < code.length(); i++) {
            if (i > 0 && i % GROUP == 0) {
                sb.append('-');
            }
            sb.append(code.charAt(i));
        }
        return sb.toString();
    }
}
