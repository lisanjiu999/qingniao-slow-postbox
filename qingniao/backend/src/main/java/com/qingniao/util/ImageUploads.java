package com.qingniao.util;

import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 图片上传安全校验：扩展名白名单 + MIME 校验 + 文件魔数嗅探，统一生成随机文件名防路径穿越与存储型 XSS */
public final class ImageUploads {

    private static final Set<String> ALLOW_EXT = Set.of("jpg", "jpeg", "png", "gif", "webp");
    private static final Set<String> ALLOW_MIME = Set.of("image/jpeg", "image/png", "image/gif", "image/webp");
    private static final Map<String, String> MIME_TO_EXT = Map.of(
            "image/jpeg", "jpg", "image/png", "png", "image/gif", "gif", "image/webp", "webp");

    private ImageUploads() {}

    /** 仅做安全校验不落盘，返回小写扩展名（供 OCR 内存识别等无需持久化场景使用） */
    public static String validate(MultipartFile file) throws Exception {
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("请先选择或拍摄信件照片");
        if (file.getSize() > 10L * 1024 * 1024) throw new IllegalArgumentException("图片不能超过 10MB，请压缩后再上传");
        String orig = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        int dot = orig.lastIndexOf('.');
        if (dot < 0 || dot == orig.length() - 1) throw new IllegalArgumentException("图片缺少文件扩展名（支持 jpg / png / gif / webp）");
        String ext = orig.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (!ALLOW_EXT.contains(ext)) throw new IllegalArgumentException("仅支持 JPG / PNG / GIF / WEBP 图片");

        String mime = file.getContentType();
        if (mime != null && !mime.isBlank() && !ALLOW_MIME.contains(mime.toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException("文件内容必须是 JPG / PNG / GIF / WEBP 图片");
        }
        if (!matchesMagic(file, ext)) {
            throw new IllegalArgumentException("文件内容与图片格式不符，请上传真实的图片文件");
        }
        return ext;
    }

    public static String mimeOfExt(String ext) {
        if ("png".equals(ext)) return "image/png";
        if ("gif".equals(ext)) return "image/gif";
        if ("webp".equals(ext)) return "image/webp";
        return "image/jpeg";
    }

    /** 保存图片并返回 /uploads/<subDir>/<filename> 形式的访问路径 */
    public static String save(MultipartFile file, String uploadDir, String subDir) throws Exception {
        String ext = validate(file);
        String name = UUID.randomUUID().toString().replace("-", "") + "." + ext;
        Path dir = Paths.get(uploadDir, subDir);
        Files.createDirectories(dir);
        Path target = dir.resolve(name).toAbsolutePath().normalize();
        if (!target.startsWith(dir.toAbsolutePath().normalize())) throw new IllegalArgumentException("非法文件路径");
        try (InputStream in = file.getInputStream()) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return "/uploads/" + subDir + "/" + name;
    }

    private static boolean matchesMagic(MultipartFile file, String ext) throws Exception {
        byte[] head = new byte[12];
        int n;
        try (InputStream in = file.getInputStream()) {
            n = in.read(head);
        }
        if (n < 4) return false;
        switch (ext) {
            case "jpg":
            case "jpeg":
                return (head[0] & 0xFF) == 0xFF && (head[1] & 0xFF) == 0xD8 && (head[2] & 0xFF) == 0xFF;
            case "png":
                return (head[0] & 0xFF) == 0x89 && head[1] == 'P' && head[2] == 'N' && head[3] == 'G';
            case "gif":
                return head[0] == 'G' && head[1] == 'I' && head[2] == 'F' && head[3] == '8';
            case "webp":
                return n >= 12 && head[0] == 'R' && head[1] == 'I' && head[2] == 'F' && head[3] == 'F'
                        && head[8] == 'W' && head[9] == 'E' && head[10] == 'B' && head[11] == 'P';
            default:
                return false;
        }
    }

    public static String mimeExtOf(String mime) {
        return mime == null ? "jpg" : MIME_TO_EXT.getOrDefault(mime, "jpg");
    }
}
