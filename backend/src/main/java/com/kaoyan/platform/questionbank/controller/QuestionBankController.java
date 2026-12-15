package com.kaoyan.platform.questionbank.controller;

import com.kaoyan.platform.common.result.PageVO;
import com.kaoyan.platform.common.result.Result;
import com.kaoyan.platform.common.support.CurrentUser;
import com.kaoyan.platform.question.vo.ImportResultVO;
import com.kaoyan.platform.questionbank.dto.QuestionBankSaveDTO;
import com.kaoyan.platform.questionbank.service.QuestionBankService;
import com.kaoyan.platform.questionbank.vo.OwnedQuestionVO;
import com.kaoyan.platform.questionbank.vo.QuestionDraftVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 我的题库：所有接口都只操作当前登录用户自己的数据。
 * 原图不落库（隐私与磁盘考虑），只保存识别后的结构化文本。
 */
@Tag(name = "我的题库")
@RestController
@RequestMapping("/api/question-bank")
public class QuestionBankController {

    private final QuestionBankService questionBankService;
    private final CurrentUser currentUser;

    public QuestionBankController(QuestionBankService questionBankService,
                                  CurrentUser currentUser) {
        this.questionBankService = questionBankService;
        this.currentUser = currentUser;
    }

    @Operation(summary = "拍照识别生成题目草稿（不落库，消耗 1 次 AI 配额）")
    @PostMapping(value = "/extract", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<QuestionDraftVO> extract(@RequestPart("file") MultipartFile file) {
        return Result.ok(questionBankService.extract(currentUser.getUserId(), file));
    }

    @Operation(summary = "保存为我的私有题")
    @PostMapping
    public Result<OwnedQuestionVO> create(@Valid @RequestBody QuestionBankSaveDTO dto) {
        return Result.ok(questionBankService.create(currentUser.getUserId(), dto));
    }

    /** 所有登录用户可用；只写入自己的题库，绝不会进公共题库。 */
    @Operation(summary = "Excel 导入我的题库")
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<ImportResultVO> importExcel(
            @RequestPart("file") MultipartFile file) throws IOException {
        return Result.ok(questionBankService.importExcel(currentUser.getUserId(), file));
    }

    @Operation(summary = "我的题库分页")
    @GetMapping("/mine")
    public Result<PageVO<OwnedQuestionVO>> mine(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size) {
        return Result.ok(questionBankService.mine(currentUser.getUserId(), page, size));
    }

    @Operation(summary = "编辑我的题目（仅 owner）")
    @PutMapping("/{id}")
    public Result<OwnedQuestionVO> update(@PathVariable Long id,
                                          @Valid @RequestBody QuestionBankSaveDTO dto) {
        return Result.ok(questionBankService.update(currentUser.getUserId(), id, dto));
    }

    @Operation(summary = "删除我的题目（仅 owner）")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        questionBankService.delete(currentUser.getUserId(), id);
        return Result.ok();
    }
}
