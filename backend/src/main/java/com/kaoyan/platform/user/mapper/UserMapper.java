package com.kaoyan.platform.user.mapper;

import com.kaoyan.platform.user.entity.User;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface UserMapper {

    User selectByUsername(@Param("username") String username);

    User selectById(@Param("id") Long id);

    /** JWT 过滤器专用：只取鉴权需要的四列，避免每个请求读整行 */
    User selectAuthStateById(@Param("id") Long id);

    java.util.List<User> selectAll();

    /** 管理端用户列表分页 */
    java.util.List<User> selectPage(@Param("offset") int offset, @Param("size") int size);

    long countAll();

    User selectByEmail(@Param("email") String email);

    int insert(User user);

    int updatePasswordHash(@Param("id") Long id, @Param("passwordHash") String passwordHash);

    int updateEmail(@Param("id") Long id, @Param("email") String email);

    int markEmailVerified(@Param("id") Long id);

    int updateRole(@Param("id") Long id, @Param("role") String role);

    /** 一条 SQL 同时改密码和角色，避免出现“密码改了但角色没变”的中间态 */
    int updatePasswordAndRole(@Param("id") Long id,
                              @Param("passwordHash") String passwordHash,
                              @Param("role") String role);

    /** 改密/登出：递增 token_version，让该用户所有旧 JWT 失效 */
    int bumpTokenVersion(@Param("id") Long id);

    /**
     * refresh 轮换专用：只有库里版本仍等于 expectedVersion 时才 +1。
     * 返回 0 说明另一个并发 refresh 已经先轮换过，本次必须判为失效。
     */
    int bumpTokenVersionIfMatch(@Param("id") Long id,
                                @Param("expectedVersion") int expectedVersion);

    /** 关闭 demo 时清掉 known demo 密码，避免“关了开关仍能登录” */
    int clearDemoUser(@Param("id") Long id);
}
