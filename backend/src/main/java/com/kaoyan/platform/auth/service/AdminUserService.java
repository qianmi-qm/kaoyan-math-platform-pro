package com.kaoyan.platform.auth.service;

import com.kaoyan.platform.auth.dto.AdminUserVO;
import com.kaoyan.platform.auth.dto.UpdateRoleRequest;
import com.kaoyan.platform.common.exception.BusinessException;
import com.kaoyan.platform.common.result.ErrorCode;
import com.kaoyan.platform.common.result.PageVO;
import com.kaoyan.platform.common.support.CurrentUser;
import com.kaoyan.platform.user.entity.User;
import com.kaoyan.platform.user.mapper.UserMapper;
import org.springframework.stereotype.Service;

@Service
public class AdminUserService {

    private static final int MAX_PAGE_SIZE = 100;

    private final UserMapper userMapper;
    private final CurrentUser currentUser;

    public AdminUserService(UserMapper userMapper, CurrentUser currentUser) {
        this.userMapper = userMapper;
        this.currentUser = currentUser;
    }

    /** 分页返回：默认第 1 页、每页 20，size 上限 100，避免一次拉全表 */
    public PageVO<AdminUserVO> list(int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(MAX_PAGE_SIZE, Math.max(1, size));
        int offset = (safePage - 1) * safeSize;
        var list = userMapper.selectPage(offset, safeSize).stream()
                .map(user -> new AdminUserVO(user.getId(), user.getUsername(),
                        user.getRole(), user.getCreatedAt()))
                .toList();
        long total = userMapper.countAll();
        return new PageVO<>(list, total, safePage, safeSize);
    }

    public void updateRole(Long userId, UpdateRoleRequest request) {
        if (currentUser.getUserId().equals(userId)) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "不能修改自己的角色");
        }
        User target = userMapper.selectById(userId);
        if (target == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        userMapper.updateRole(userId, request.getRole());
    }
}
