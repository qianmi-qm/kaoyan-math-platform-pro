package com.kaoyan.platform.common.support;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * 统一的哈希工具：三处重复的 SHA-256 实现收敛到这里。
 *
 * 输出固定为 64 位小写十六进制、无分隔符 —— 数据库里已有的 token / 题干哈希
 * 都是这个格式，换实现时不能改格式，否则旧数据全部对不上。
 */
public final class Hashing {

    private Hashing() {
    }

    public static String sha256Hex(String value) {
        String text = value == null ? "" : value;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(64);
            for (byte b : digest) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 算法不可用", e);
        }
    }
}
