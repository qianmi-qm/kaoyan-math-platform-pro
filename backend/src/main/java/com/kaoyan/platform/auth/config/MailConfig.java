package com.kaoyan.platform.auth.config;

import java.util.Properties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/**
 * 邮件发信器：只有配了 MAIL_HOST 才创建这个 Bean。
 *
 * <p>为什么不直接用 Spring Boot 的 spring.mail.* 自动配置：
 * 自动配置的触发条件是"该属性存在"，而环境变量占位符 ${MAIL_HOST:-} 在未配置时
 * 会解析成空字符串——属性依然"存在"，于是会创建一个 host 为空的 JavaMailSenderImpl。
 * AuthMailService 一旦取到非 null 的发信器就会尝试发送，每次都抛异常再降级，
 * 日志里全是失败告警，还掩盖了真正的原因（没配 SMTP）。
 *
 * <p>这里显式按"host 非空"决定是否建 Bean；未配置时 ObjectProvider 拿到 null，
 * AuthMailService 直接走本地日志分支，行为清晰。
 */
@Configuration
public class MailConfig {

    @Bean
    @ConditionalOnExpression("'${app.mail.host:}'.length() > 0")
    public JavaMailSender javaMailSender(
            @Value("${app.mail.host}") String host,
            @Value("${app.mail.port:465}") int port,
            @Value("${app.mail.username:}") String username,
            @Value("${app.mail.password:}") String password) {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(host);
        sender.setPort(port);
        sender.setUsername(username);
        sender.setPassword(password);
        sender.setDefaultEncoding("UTF-8");

        Properties props = sender.getJavaMailProperties();
        // 465 是隐式 SSL（连上即加密），587 是显式 STARTTLS（先明文握手再升级）。
        // 两者不能同时开，否则 JavaMail 会直接报握手失败。
        if (port == 465) {
            props.put("mail.smtp.ssl.enable", "true");
        } else {
            props.put("mail.smtp.starttls.enable", "true");
        }
        props.put("mail.smtp.auth", String.valueOf(!username.isBlank()));
        // 超时必须设：SMTP 服务器无响应时默认会挂很久，把异步发信线程池占满
        props.put("mail.smtp.connectiontimeout", "10000");
        props.put("mail.smtp.timeout", "10000");
        props.put("mail.smtp.writetimeout", "10000");
        return sender;
    }
}
