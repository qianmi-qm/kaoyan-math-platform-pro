package com.kaoyan.platform.questionbank.service;

import com.kaoyan.platform.common.result.PageVO;
import com.kaoyan.platform.questionbank.dto.QuestionBankSaveDTO;
import com.kaoyan.platform.questionbank.vo.OwnedQuestionVO;
import com.kaoyan.platform.questionbank.vo.QuestionDraftVO;
import org.springframework.web.multipart.MultipartFile;

public interface QuestionBankService {

    /** 拍照识别生成草稿：消耗 1 次 AI 配额，不落库，不保存原图 */
    QuestionDraftVO extract(Long userId, MultipartFile file);

    /** 保存为用户私有题（owner_id = 当前用户） */
    OwnedQuestionVO create(Long userId, QuestionBankSaveDTO dto);

    /** 我的题库分页 */
    PageVO<OwnedQuestionVO> mine(Long userId, int page, int size);

    /** 编辑：仅 owner 可操作，他人返回 4030 */
    OwnedQuestionVO update(Long userId, Long id, QuestionBankSaveDTO dto);

    /** 删除：仅 owner 可操作，他人返回 4030 */
    void delete(Long userId, Long id);
}
