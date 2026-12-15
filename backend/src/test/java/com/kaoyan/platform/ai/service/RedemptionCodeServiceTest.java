package com.kaoyan.platform.ai.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.kaoyan.platform.ai.entity.RedemptionCode;
import com.kaoyan.platform.ai.mapper.AiBonusQuotaMapper;
import com.kaoyan.platform.ai.mapper.RedemptionCodeMapper;
import com.kaoyan.platform.ai.vo.AiQuotaVO;
import com.kaoyan.platform.common.exception.BusinessException;
import com.kaoyan.platform.common.result.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RedemptionCodeServiceTest {

    @Mock
    private RedemptionCodeMapper codeMapper;

    @Mock
    private AiBonusQuotaMapper bonusMapper;

    @Mock
    private AiQuotaService quotaService;

    private RedemptionCodeService service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-11-15T02:00:00Z"), ZoneOffset.UTC);
        service = new RedemptionCodeService(codeMapper, bonusMapper, quotaService, clock);
    }

    @Test
    @DisplayName("生成卡密：数量正确、带分隔符、入库的是去横线的大写码")
    void generateWritesNormalizedCode() {
        when(codeMapper.insertIgnore(anyString(), anyInt(), any())).thenReturn(1);

        List<String> codes = service.generate(9L, 3, 10);

        assertEquals(3, codes.size());
        codes.forEach(c -> assertTrue(c.matches("[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}"), c));

        ArgumentCaptor<String> saved = ArgumentCaptor.forClass(String.class);
        verify(codeMapper, org.mockito.Mockito.times(3)).insertIgnore(saved.capture(), eq(10), eq(9L));
        saved.getAllValues().forEach(c -> assertEquals(12, c.length(), "库里不存横线"));
    }

    @Test
    @DisplayName("撞码：INSERT IGNORE 返回 0 时重新生成，直到凑够数量")
    void generateRetriesOnCollision() {
        when(codeMapper.insertIgnore(anyString(), anyInt(), any()))
                .thenReturn(0)
                .thenReturn(1);

        List<String> codes = service.generate(9L, 1, 10);

        assertEquals(1, codes.size());
        verify(codeMapper, org.mockito.Mockito.times(2)).insertIgnore(anyString(), eq(10), eq(9L));
    }

    @Test
    @DisplayName("生成数量/次数越界：直接拒绝，不碰数据库")
    void generateRejectsInvalidRange() {
        assertThrows(BusinessException.class, () -> service.generate(9L, 0, 10));
        assertThrows(BusinessException.class, () -> service.generate(9L, 101, 10));
        assertThrows(BusinessException.class, () -> service.generate(9L, 1, 0));
        verify(codeMapper, never()).insertIgnore(anyString(), anyInt(), any());
    }

    @Test
    @DisplayName("兑换成功：加次数并返回最新配额")
    void redeemAddsTimes() {
        when(codeMapper.selectByCode("ABCDEFGHJKLM")).thenReturn(unused("ABCDEFGHJKLM", 10));
        when(codeMapper.markRedeemed(eq("ABCDEFGHJKLM"), eq(7L), any())).thenReturn(1);
        AiQuotaVO expected = new AiQuotaVO(LocalDate.of(2026, 11, 9), 10, 10, 0, 10, 25, 0, 25);
        when(quotaService.quota(7L)).thenReturn(expected);

        AiQuotaVO actual = service.redeem(7L, "abcd-efgh-jklm");

        assertEquals(expected, actual);
        verify(bonusMapper).addTimes(7L, 10);
    }

    @Test
    @DisplayName("并发兑同一张码：条件更新抢不到就报已使用，且不加次数")
    void redeemLosesRaceWithoutAddingTimes() {
        when(codeMapper.selectByCode("ABCDEFGHJKLM")).thenReturn(unused("ABCDEFGHJKLM", 10));
        when(codeMapper.markRedeemed(eq("ABCDEFGHJKLM"), eq(7L), any())).thenReturn(0);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.redeem(7L, "ABCDEFGHJKLM"));

        assertEquals(ErrorCode.CONFLICT, e.getErrorCode());
        verify(bonusMapper, never()).addTimes(any(), anyInt());
    }

    @Test
    @DisplayName("码不存在：参数错误")
    void redeemUnknownCode() {
        when(codeMapper.selectByCode("ABCDEFGHJKLM")).thenReturn(null);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.redeem(7L, "ABCDEFGHJKLM"));

        assertEquals(ErrorCode.PARAM_ERROR, e.getErrorCode());
    }

    @Test
    @DisplayName("已使用的码：冲突")
    void redeemUsedCode() {
        RedemptionCode used = unused("ABCDEFGHJKLM", 10);
        used.setStatus(RedemptionCode.STATUS_USED);
        when(codeMapper.selectByCode("ABCDEFGHJKLM")).thenReturn(used);

        BusinessException e = assertThrows(BusinessException.class,
                () -> service.redeem(7L, "ABCDEFGHJKLM"));

        assertEquals(ErrorCode.CONFLICT, e.getErrorCode());
    }

    @Test
    @DisplayName("长度不对：不查库直接拒绝（也挡住 SQL 注入式的乱输）")
    void redeemRejectsWrongLength() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.redeem(7L, "abc"));

        assertEquals(ErrorCode.PARAM_ERROR, e.getErrorCode());
        verify(codeMapper, never()).selectByCode(anyString());
    }

    private RedemptionCode unused(String code, int times) {
        RedemptionCode rc = new RedemptionCode();
        rc.setCode(code);
        rc.setTimes(times);
        rc.setStatus(RedemptionCode.STATUS_UNUSED);
        return rc;
    }
}
