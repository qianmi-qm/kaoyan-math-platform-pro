package com.kaoyan.platform.auth.security;

import com.kaoyan.platform.auth.config.JwtProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Service;

/**
 * JWT 的签发与解析：只负责"造 token / 验 token"，不关心业务、不查库。
 *
 * <p>双 token 设计（access + refresh）：
 * <ul>
 *   <li>access：短期（默认按小时），每次业务请求都带在 Authorization 头里。
 *       有效期短，是因为 JWT 一旦签发就无法"收回"，泄露后的暴露窗口只能靠短有效期压缩。</li>
 *   <li>refresh：长期（默认按天），只在 /auth/refresh 用一次，用来换新的 access。
 *       它不参与业务请求，暴露面小；换发时会同时轮换（AuthService.refresh 里递增 tokenVersion），
 *       旧 access 和旧 refresh 一起作废，等价于"一次性凭证"。</li>
 * </ul>
 *
 * <p>两个自定义 claim 是这套方案能"可撤销"的关键：
 * <ul>
 *   <li>type：区分 access / refresh。解析时强校验类型，防止有人拿长期 refresh
 *       当 access 直接调业务接口 —— 否则短期失效就形同虚设。</li>
 *   <li>ver：签发时的 tokenVersion。用户改密码 / 登出 / 刷新时数据库里的
 *       token_version 会 +1，旧 token 的 ver 就对不上了；过滤器每个请求比对一次即可撤销。</li>
 * </ul>
 *
 * <p>签名算法用 HS256（对称密钥）：单实例部署下最简单，验证不需要额外 IO。
 * 若将来要多服务共享公钥验证，应换成 RS256，私钥只留在认证服务。
 */
@Service
public class JwtService {

    private static final String TYPE_ACCESS = "access";
    private static final String TYPE_REFRESH = "refresh";

    private final SecretKey key;
    private final long expireSeconds;
    private final long refreshExpireSeconds;

    public JwtService(JwtProperties properties) {
        String secret = properties.getSecret();
        // 构造期就失败（fail fast），而不是等到第一个用户登录才报错：
        // 1) HS256 要求密钥至少 256 bit（32 字节），否则 jjwt 会抛 WeakKeyException，
        //    而"弱密钥"意味着攻击者可以暴力猜出密钥后自己伪造任意用户的 token；
        // 2) 明确拒绝示例值 change-me / dev-only：仓库里带默认 secret 等于公开后门，
        //    宁可启动失败也不允许线上跑着一个所有人都知道的密钥；
        // 3) 在这里抛 IllegalStateException 会让 Spring 启动中断，问题在部署阶段暴露，
        //    而不是变成运行期偶发的 401。
        if (secret == null || secret.isBlank() || secret.getBytes(StandardCharsets.UTF_8).length < 32
                || secret.contains("change-me") || secret.contains("dev-only")) {
            throw new IllegalStateException(
                    "JWT_SECRET 未配置或仍是示例值：请设置至少 32 字节的随机密钥");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expireSeconds = Duration.ofHours(Math.max(1, properties.getExpireHours())).toSeconds();
        this.refreshExpireSeconds = Duration.ofDays(Math.max(1, properties.getRefreshExpireDays())).toSeconds();
    }

    /** 兼容单用户时期的老调用方：ver 固定 0，等价于"从未被撤销过"的初始版本。 */
    public String generate(Long userId, String username) {
        return generate(userId, username, 0);
    }

    public String generate(Long userId, String username, int tokenVersion) {
        return build(userId, username, tokenVersion, TYPE_ACCESS, expireSeconds);
    }

    public String generateRefresh(Long userId, String username, int tokenVersion) {
        return build(userId, username, tokenVersion, TYPE_REFRESH, refreshExpireSeconds);
    }

    public LoginUser parse(String token) {
        return parse(token, TYPE_ACCESS);
    }

    public LoginUser parseRefresh(String token) {
        return parse(token, TYPE_REFRESH);
    }

    private LoginUser parse(String token, String expectedType) {
        // parseClaimsJws 一次性完成两件事：验签（防伪造/篡改）和校验 exp（防过期）。
        // 签名不对、格式不对、已过期都会抛 JwtException 的子类，由调用方统一处理；
        // 不要自己 decode 后手动比 exp，那样很容易漏掉签名校验。
        Claims claims = Jwts.parserBuilder()
                .setSigningKey(key)
                .build()
                .parseClaimsJws(token)
                .getBody();
        // 类型强校验：refresh 的有效期是 access 的几十倍，若允许它直接当 access 用，
        // "access 短期"这个安全假设就被绕过了，所以两个入口必须各自只认自己的 type。
        if (!expectedType.equals(claims.get("type", String.class))) {
            throw new JwtException("token 类型不匹配");
        }
        // ver 缺失按 0 处理：兼容上线前签发、还没有该 claim 的历史 token。
        Integer version = claims.get("ver", Integer.class);
        return new LoginUser(Long.valueOf(claims.getSubject()),
                claims.get("username", String.class), version == null ? 0 : version);
    }

    private String build(Long userId, String username, int tokenVersion,
                         String type, long ttlSeconds) {
        Instant now = Instant.now();
        // payload 只放"识别身份"和"判断是否失效"必需的最小信息。
        // JWT 是 base64url 编码而非加密，任何人都能解开看内容，所以绝不能放密码、
        // 邮箱、手机号这类敏感字段；角色也没放进来 —— 角色会变，而且过滤器本来就要查库，
        // 直接取库里的最新值反而更准。
        return Jwts.builder()
                .setSubject(String.valueOf(userId))
                .claim("username", username)
                .claim("ver", tokenVersion)
                .claim("type", type)
                .setIssuedAt(Date.from(now))
                .setExpiration(Date.from(now.plusSeconds(ttlSeconds)))
                .signWith(key, SignatureAlgorithm.HS256)
                .compact();
    }

    public long getExpireSeconds() {
        return expireSeconds;
    }

    public long getRefreshExpireSeconds() {
        return refreshExpireSeconds;
    }
}
