package com.kaoyan.platform.auth.security;

import com.kaoyan.platform.user.entity.User;
import com.kaoyan.platform.user.mapper.UserMapper;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * JWT 鉴权过滤器：把请求头里的 token 翻译成 SecurityContext 里的"当前用户"。
 *
 * <p>在 Security 过滤器链中的位置：由 SecurityConfig 用
 * {@code addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)} 插入，
 * 即"在授权判断之前"执行。它不决定放行或拒绝，只决定"这个请求认不认得出来是谁"：
 * 认得出来就写入 Authentication，认不出来就清空上下文继续往下走，
 * 最终由 {@code anyRequest().authenticated()} 和 RestAuthenticationEntryPoint 统一回 401。
 *
 * <p>为什么不在过滤器里直接写 401：
 * 登录、注册、刷新这些白名单接口也可能带着一个过期的 token，如果过滤器见到坏 token
 * 就立刻返回 401，会把本来该放行的请求也拦掉；而且自己拼 JSON 会和全局异常处理
 * 的响应格式不一致。让"认证失败"表现为'没有 Authentication'，是 Spring Security 的惯例。
 *
 * <p>为什么每个请求都要查一次库比对 tokenVersion：
 * JWT 是自包含的（无状态），服务端没有会话可删，天然无法撤销；
 * tokenVersion 把"撤销"变成一次版本号比对 —— 改密码、登出、刷新 token 时
 * 数据库里的 token_version 会 +1，旧 token 里的 ver 立刻对不上。
 * 代价是每个请求多一次主键查询；这是"可撤销"换来的成本（真到瓶颈可以加短 TTL 缓存，
 * 但要接受"撤销最多延迟一个 TTL"）。
 *
 * <p>继承 OncePerRequestFilter 而不是实现 Filter：保证一次请求只执行一次，
 * 并且默认不会在 ASYNC / ERROR 二次派发时重复解析（SSE 场景很关键，
 * SecurityConfig 里也显式放行了 ASYNC/ERROR dispatch）。
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER = "Bearer ";

    private final JwtService jwtService;
    private final UserMapper userMapper;

    public JwtAuthenticationFilter(JwtService jwtService, UserMapper userMapper) {
        this.jwtService = jwtService;
        this.userMapper = userMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        // 只认 "Bearer " 前缀（大小写敏感，符合 RFC 6750 的常见写法）。
        // substring 可能得到空串，交给 parse 抛 IllegalArgumentException，由下面统一 catch。
        if (StringUtils.hasText(header) && header.startsWith(BEARER)) {
            try {
                LoginUser parsed = jwtService.parse(header.substring(BEARER.length()));
                // 必须查库：token 里的 sub 只是"曾经是谁"，用户可能已被删除、被降级、被撤销。
                // 只信签名验证过的 id 还不够，权限和版本号都要以数据库为准。
                // 这里只需要 id/username/role/token_version，用精简查询避免每个请求读整行。
                User user = userMapper.selectAuthStateById(parsed.id());
                if (user != null) {
                    int currentVersion = user.getTokenVersion() == null ? 0 : user.getTokenVersion();
                    // 无状态 token 的"撤销"就发生在这里：版本对不上 => 这个 token 已被作废
                    // （登出 / 改密码 / 刷新轮换都会让库里的 version +1）。
                    // 注意处理方式：清空上下文后"继续走链"，而不是直接 return 一个空响应，
                    // 否则请求会因没有响应体而表现为诡异的 200/连接挂起。
                    if (parsed.tokenVersion() != currentVersion) {
                        SecurityContextHolder.clearContext();
                        filterChain.doFilter(request, response);
                        return;
                    }
                    // principal 用数据库里的最新用户名和版本，而不是 token 里的快照：
                    // 用户改过昵称后，日志/审计里应该显示新名字。
                    LoginUser principal = new LoginUser(user.getId(), user.getUsername(),
                            currentVersion);
                    // 角色兜底 USER：数据库里 role 为空时按最小权限处理，绝不能兜成 ADMIN。
                    // Spring Security 的 hasRole("ADMIN") 会自动比对 "ROLE_ADMIN"，所以这里要加前缀。
                    String role = StringUtils.hasText(user.getRole()) ? user.getRole() : "USER";
                    // 第二个参数 credentials 传 null：JWT 场景没有密码可放，
                    // 留着会让后续代码误以为可以拿到明文凭证。
                    UsernamePasswordAuthenticationToken authentication =
                            new UsernamePasswordAuthenticationToken(principal, null,
                                    List.of(new SimpleGrantedAuthority("ROLE_" + role)));
                    // details 里放 remoteAddress/sessionId，供审计或风控取用（不参与鉴权）。
                    authentication.setDetails(
                            new WebAuthenticationDetailsSource().buildDetails(request));
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                }
            } catch (JwtException | IllegalArgumentException e) {
                // 解析失败（签名错、过期、类型不对、sub 非数字）只清上下文，不写响应、不抛出去：
                // 抛出 500 会泄漏内部细节，也让白名单接口被误伤。真正的 401 由 EntryPoint 统一产生。
                SecurityContextHolder.clearContext();
            }
        }
        filterChain.doFilter(request, response);
    }
}
