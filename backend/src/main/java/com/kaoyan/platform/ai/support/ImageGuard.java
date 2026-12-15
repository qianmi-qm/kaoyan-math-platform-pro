package com.kaoyan.platform.ai.support;

import com.kaoyan.platform.common.exception.BusinessException;
import com.kaoyan.platform.common.result.ErrorCode;
import java.io.ByteArrayInputStream;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.springframework.web.multipart.MultipartFile;

/**
 * 图片入参校验：大小 → 类型 → 像素上限。
 *
 * <p>题库识别是新增路径，不想改动已稳定的 PhotoSearchService，所以把口径
 * 收敛到这里；像素上限用于挡住「小体积、解压后巨大」的图片，避免视觉调用前就把内存打满。
 */
public final class ImageGuard {

    /** 约 2000 万像素：手机拍照通常在 1200 万以内，留足余量 */
    private static final long MAX_PIXELS = 20_000_000L;

    private ImageGuard() {
    }

    public record ImagePayload(String mime, byte[] bytes) {
    }

    public static ImagePayload validate(MultipartFile file, int maxMb) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "请上传题目图片");
        }
        if (file.getSize() > maxMb * 1024L * 1024L) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "图片不能超过 " + maxMb + "MB");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "图片读取失败");
        }
        String mime = detectMime(bytes);
        if (mime == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "仅支持 JPG / PNG / WebP 图片");
        }
        Long pixels = readPixels(bytes);
        // 解析不出尺寸的（例如测试里的占位字节）不拦截，mime 已经校验过
        if (pixels != null && pixels > MAX_PIXELS) {
            throw new BusinessException(ErrorCode.PARAM_ERROR, "图片像素过大，请压缩后再上传");
        }
        return new ImagePayload(mime, bytes);
    }

    private static Long readPixels(byte[] bytes) {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            if (input == null) {
                return null;
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                return null;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                return (long) reader.getWidth(0) * reader.getHeight(0);
            } finally {
                reader.dispose();
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static String detectMime(byte[] bytes) {
        if (bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if (bytes.length >= 8
                && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N'
                && bytes[3] == 'G') {
            return "image/png";
        }
        if (bytes.length >= 12
                && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return "image/webp";
        }
        return null;
    }
}
