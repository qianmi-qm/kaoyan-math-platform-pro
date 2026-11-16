package com.kaoyan.platform.questionbank.service;

import com.kaoyan.platform.common.result.PageVO;
import com.kaoyan.platform.question.vo.ImportResultVO;
import com.kaoyan.platform.questionbank.dto.QuestionBankSaveDTO;
import com.kaoyan.platform.questionbank.vo.OwnedQuestionVO;
import com.kaoyan.platform.questionbank.vo.QuestionDraftVO;
import java.io.IOException;
import org.springframework.web.multipart.MultipartFile;

public interface QuestionBankService {

    /** 拍照识别生成草稿：不落库、不保存原图、不消耗 AI 配额 */
    QuestionDraftVO extract(Long userId, MultipartFile file);

    /** Excel 导入到当前用户自己的题库（不写公共题库） */
    ImportResultVO importExcel(Long userId, MultipartFile file) throws IOException;

    /** 保存为用户私有题（owner_id = 当前用户） */
    OwnedQuestionVO create(Long userId, QuestionBankSaveDTO dto);

    /** 我的题库分页 */
    PageVO<OwnedQuestionVO> mine(Long userId, int page, int size);

    /** 编辑：仅 owner 可操作，他人返回 4030 */
    OwnedQuestionVO update(Long userId, Long id, QuestionBankSaveDTO dto);

    /** 删除：仅 owner 可操作，他人返回 4030 */
    void delete(Long userId, Long id);
}
