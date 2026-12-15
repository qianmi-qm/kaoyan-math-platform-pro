package com.kaoyan.platform.ai.controller;

import com.kaoyan.platform.ai.dto.GenerateCodesRequest;
import com.kaoyan.platform.ai.service.RedemptionCodeService;
import com.kaoyan.platform.ai.vo.RedemptionCodeVO;
import com.kaoyan.platform.common.result.Result;
import com.kaoyan.platform.common.support.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 卡密管理：只有管理员能进（/api/admin/** 已在 SecurityConfig 限制为 ADMIN）。 */
@Tag(name = "AI 卡密")
@RestController
@RequestMapping("/api/admin/redemption-codes")
public class AdminRedemptionCodeController {

    private final RedemptionCodeService redemptionCodeService;
    private final CurrentUser currentUser;

    public AdminRedemptionCodeController(RedemptionCodeService redemptionCodeService,
                                         CurrentUser currentUser) {
        this.redemptionCodeService = redemptionCodeService;
        this.currentUser = currentUser;
    }

    @Operation(summary = "批量生成卡密，返回带分隔符的码（可直接复制发给用户）")
    @PostMapping
    public Result<List<String>> generate(@RequestBody GenerateCodesRequest request) {
        return Result.ok(redemptionCodeService.generate(
                currentUser.getUserId(), request.getCount(), request.getTimes()));
    }

    @Operation(summary = "卡密列表：status=0 未使用 / 1 已使用，不传查全部")
    @GetMapping
    public Result<List<RedemptionCodeVO>> list(
            @RequestParam(required = false) Integer status,
            @RequestParam(defaultValue = "100") int limit) {
        return Result.ok(redemptionCodeService.list(status, limit));
    }
}
