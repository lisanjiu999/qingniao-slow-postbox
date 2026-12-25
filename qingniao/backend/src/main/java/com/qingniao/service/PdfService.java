package com.qingniao.service;

import com.qingniao.entity.Letter;
import com.qingniao.entity.Reply;
import com.qingniao.entity.Student;
import com.qingniao.mapper.LetterMapper;
import com.qingniao.mapper.ReplyMapper;
import com.qingniao.mapper.StudentMapper;
import lombok.RequiredArgsConstructor;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 回信信笺：A5 暖纸色可打印 PDF（纸电融合闭环的"电→纸"出口） */
@Service
public class PdfService {

    private final ReplyMapper replyMapper;
    private final LetterMapper letterMapper;
    private final StudentMapper studentMapper;

    @Value("${qingniao.upload-dir}")
    private String uploadDir;

    public PdfService(ReplyMapper replyMapper, LetterMapper letterMapper, StudentMapper studentMapper) {
        this.replyMapper = replyMapper;
        this.letterMapper = letterMapper;
        this.studentMapper = studentMapper;
    }

    private static final float A5_W = 419.53f, A5_H = 595.28f;
    private static final Color PAPER = new Color(0xFA, 0xF6, 0xF0);
    private static final Color SAGE = new Color(0x6B, 0x8E, 0x78);
    private static final Color ORANGE = new Color(0xE8, 0x98, 0x5E);
    private static final Color INK = new Color(0x3A, 0x3A, 0x38);

    public byte[] replyPdf(Long letterId) {
        Letter letter = letterMapper.findById(letterId);
        Reply reply = replyMapper.findByLetter(letterId);
        if (letter == null || reply == null) throw new IllegalArgumentException("该信件尚无已寄出的回信");
        Student student = studentMapper.findById(letter.getStudentId());
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDFont font = loadChineseFont(doc);
            Map<Integer, Boolean> glyphCache = new HashMap<>();

            PDPage page = newPage(doc, font);
            // 追加模式写入正文，保留 newPage 里预先绘制的暖纸色底纹与邮戳装饰
            PDPageContentStream cs = new PDPageContentStream(doc, page,
                    PDPageContentStream.AppendMode.APPEND, true, true);
            try {
                drawHeader(cs, font, student, glyphCache);
                boolean hasPhoto = isPrintablePhoto(reply.getImagePath());
                float minY = hasPhoto ? 238f : 80f;
                float y = A5_H - 140;
                List<String> lines = wrap(reply.getContent(), font, 10.5f, A5_W - 80, glyphCache);
                int idx = 0;
                while (idx < lines.size()) {
                    if (y < minY) {
                        // 正文超出一页时自动换页续写，避免压到照片或丢字
                        cs.close();
                        cs = new PDPageContentStream(doc, newPage(doc, font),
                                PDPageContentStream.AppendMode.APPEND, true, true);
                        y = A5_H - 80;
                        minY = 80f;
                    }
                    text(cs, font, 10.5f, INK, 40, y, lines.get(idx++), glyphCache);
                    y -= 18;
                }
                float tailY = y - 8;

                if (hasPhoto) {
                    try {
                        Path base = Paths.get(uploadDir).toAbsolutePath().normalize();
                        Path imgFile = base.resolve(reply.getImagePath().substring("/uploads/".length())).normalize();
                        if (imgFile.startsWith(base) && imgFile.toFile().exists()) {
                            PDImageXObject img = PDImageXObject.createFromFile(imgFile.toString(), doc);
                            float maxW = 150f, maxH = 112f;
                            float scale = Math.min(maxW / img.getWidth(), maxH / img.getHeight());
                            float w = img.getWidth() * scale, h = img.getHeight() * scale;
                            float fx = A5_W - 42 - w;
                            float fy = 226 - h - 8;
                            if (fy - 22 < 56) fy = 56 + h + 22;
                            cs.setNonStrokingColor(Color.WHITE);
                            cs.addRect(fx - 7, fy - 20, w + 14, h + 27);
                            cs.fill();
                            cs.setStrokingColor(new Color(0xD8, 0xCE, 0xBC));
                            cs.setLineWidth(0.8f);
                            cs.addRect(fx - 7, fy - 20, w + 14, h + 27);
                            cs.stroke();
                            cs.drawImage(img, fx, fy, w, h);
                            text(cs, font, 8, SAGE, fx, fy - 13, "青鸟随信寄来的小画 / 照片", glyphCache);
                            tailY = Math.min(tailY, fy - 26);
                        }
                    } catch (Exception ignored) {
                        // 照片读取异常不影响纯文字信笺打印
                    }
                }
                // 落款
                String date = reply.getCreatedAt() == null ? "" :
                        reply.getCreatedAt().format(DateTimeFormatter.ofPattern("yyyy年MM月dd日"));
                float signY = Math.max(58, tailY - 4);
                text(cs, font, 10, SAGE, 40, signY, "—— 青鸟3号邮局 · " + date, glyphCache);
            } finally {
                cs.close();
            }
            doc.save(out);
            return out.toByteArray();
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("生成信笺PDF失败", e);
        }
    }

    private PDPage newPage(PDDocument doc, PDFont font) throws Exception {
        PDPage p = new PDPage(new PDRectangle(A5_W, A5_H));
        doc.addPage(p);
        try (PDPageContentStream bg = new PDPageContentStream(doc, p)) {
            bg.setNonStrokingColor(PAPER);
            bg.addRect(0, 0, A5_W, A5_H);
            bg.fill();
            Map<Integer, Boolean> cache = new HashMap<>();
            bg.setStrokingColor(SAGE);
            bg.setLineWidth(1.5f);
            circle(bg, A5_W - 68, A5_H - 64, 32);
            bg.stroke();
            text(bg, font, 9, SAGE, A5_W - 92, A5_H - 60, "青鸟慢递", cache);
            text(bg, font, 7, SAGE, A5_W - 95, A5_H - 74, "QN·SLOW POST", cache);
            text(bg, font, 8.5f, ORANGE, 40, 40, "世界没有忘记回你的信。想说话的时候，邮筒一直在这里。", cache);
        }
        return p;
    }

    private void drawHeader(PDPageContentStream cs, PDFont font, Student student, Map<Integer, Boolean> cache) throws Exception {
        text(cs, font, 16, INK, 40, A5_H - 70, "来自青鸟3号邮局的回信", cache);
        cs.setStrokingColor(ORANGE);
        cs.setLineWidth(2f);
        cs.moveTo(40, A5_H - 84);
        cs.lineTo(A5_W - 40, A5_H - 84);
        cs.stroke();
        text(cs, font, 11, INK, 40, A5_H - 112, "亲爱的 " + student.getNickname() + "（" + student.getAnonymousCode() + "）：", cache);
    }

    private static boolean isPrintablePhoto(String path) {
        if (path == null || !path.startsWith("/uploads/")) return false;
        String lower = path.toLowerCase(java.util.Locale.ROOT);
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png");
    }

    private PDFont loadChineseFont(PDDocument doc) throws Exception {
        String[] candidates = {"C:/Windows/Fonts/simhei.ttf", "C:/Windows/Fonts/simkai.ttf", "C:/Windows/Fonts/simsun.ttc"};
        for (String path : candidates) {
            File f = new File(path);
            if (f.exists() && path.endsWith(".ttf")) {
                return PDType0Font.load(doc, f);
            }
        }
        File ttc = new File("C:/Windows/Fonts/simsun.ttc");
        if (ttc.exists()) {
            var ttcObj = new org.apache.fontbox.ttf.TrueTypeCollection(ttc);
            final org.apache.fontbox.ttf.TrueTypeFont[] holder = new org.apache.fontbox.ttf.TrueTypeFont[1];
            ttcObj.processAllFonts(ttf -> { if (holder[0] == null) holder[0] = ttf; });
            return PDType0Font.load(doc, holder[0], true);
        }
        throw new IllegalStateException("未找到可用中文字体（simhei.ttf / simsun.ttc）");
    }

    private void circle(PDPageContentStream cs, float cx, float cy, float r) throws Exception {
        float k = 0.5523f * r;
        cs.moveTo(cx + r, cy);
        cs.curveTo(cx + r, cy + k, cx + k, cy + r, cx, cy + r);
        cs.curveTo(cx - k, cy + r, cx - r, cy + k, cx - r, cy);
        cs.curveTo(cx - r, cy - k, cx - k, cy - r, cx, cy - r);
        cs.curveTo(cx + k, cy - r, cx + r, cy - k, cx + r, cy);
    }

    /** 过滤字体不支持的特殊字符（如 emoji），防止 PDFBox showText 抛异常导致整封信下载失败 */
    private String sanitize(PDFont font, String s, Map<Integer, Boolean> cache) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length();) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == '\n' || cp == '\r' || cp == '\t') continue;
            Boolean ok = cache.computeIfAbsent(cp, k -> {
                try {
                    font.getStringWidth(new String(Character.toChars(k)));
                    return true;
                } catch (Exception e) {
                    return false;
                }
            });
            if (ok) sb.appendCodePoint(cp);
        }
        return sb.toString();
    }

    private void text(PDPageContentStream cs, PDFont font, float size, Color color, float x, float y, String s,
                     Map<Integer, Boolean> cache) throws Exception {
        String clean = sanitize(font, s, cache);
        if (clean.isEmpty()) return;
        cs.beginText();
        cs.setFont(font, size);
        cs.setNonStrokingColor(color);
        cs.newLineAtOffset(x, y);
        cs.showText(clean);
        cs.endText();
    }

    private List<String> wrap(String text, PDFont font, float size, float maxWidth, Map<Integer, Boolean> cache) throws Exception {
        List<String> lines = new ArrayList<>();
        String cleanText = sanitize(font, text == null ? "" : text, cache);
        for (String para : cleanText.split("\n")) {
            StringBuilder line = new StringBuilder();
            for (int i = 0; i < para.length(); i++) {
                char c = para.charAt(i);
                if (font.getStringWidth(line.toString() + c) / 1000 * size > maxWidth) {
                    lines.add(line.toString());
                    line = new StringBuilder();
                }
                line.append(c);
            }
            lines.add(line.toString());
        }
        return lines;
    }
}
