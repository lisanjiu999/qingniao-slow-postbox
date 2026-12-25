package com.qingniao.controller;

import com.qingniao.entity.AppUser;
import com.qingniao.entity.Letter;
import com.qingniao.entity.Reply;
import com.qingniao.entity.Student;
import com.qingniao.engine.LlmClient;
import com.qingniao.mapper.LetterMapper;
import com.qingniao.mapper.ReplyMapper;
import com.qingniao.mapper.StudentMapper;
import com.qingniao.service.EffectivenessService;
import com.qingniao.service.LetterService;
import com.qingniao.service.PdfService;
import com.qingniao.util.ImageUploads;
import com.qingniao.util.JsonUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

@RestController
@RequestMapping("/api/school")
@RequiredArgsConstructor
public class SchoolController {

    private final StudentMapper studentMapper;
    private final LetterMapper letterMapper;
    private final ReplyMapper replyMapper;
    private final LetterService letterService;
    private final PdfService pdfService;
    private final LlmClient llmClient;
    private final EffectivenessService effectivenessService;

    @Value("${qingniao.upload-dir}")
    private String uploadDir;

    @GetMapping("/students")
    public List<Student> students(@RequestAttribute("currentUser") AppUser user) {
        return studentMapper.findBySchool(user.getSchoolId());
    }

    @PostMapping("/students")
    public Student addStudent(@RequestAttribute("currentUser") AppUser user, @RequestBody Map<String, String> body) {
        String nickname = body.get("nickname") == null ? "" : body.get("nickname").trim();
        if (nickname.isEmpty()) throw new IllegalArgumentException("请填写孩子的化名昵称");
        if (nickname.length() > 30) throw new IllegalArgumentException("化名昵称请控制在 30 字以内");
        String grade = body.getOrDefault("gradeBand", "初中");
        if (!List.of("小学", "初中", "高中").contains(grade)) grade = "初中";
        String local = body.get("localName") == null ? "" : body.get("localName").trim();
        if (local.length() > 30) throw new IllegalArgumentException("真实姓名请控制在 30 字以内");
        Student s = new Student();
        String code;
        do {
            code = "QN-2026-" + String.format("%04d", ThreadLocalRandom.current().nextInt(10000));
        } while (studentMapper.findByCode(code) != null);
        s.setAnonymousCode(code);
        s.setNickname(nickname);
        s.setGradeBand(grade);
        s.setLocalName(local.isEmpty() ? null : local);
        s.setSchoolId(user.getSchoolId());
        studentMapper.insert(s);
        return s;
    }

    /** 明信片拍照上传：图片存档 + 文字（OCR 结果人工核对后）入库，manualLevel 支持老师指定天气（AUTO/空 为自动识别） */
    @PostMapping("/letters")
    public Map<String, Object> upload(@RequestAttribute("currentUser") AppUser user,
                                      @RequestParam("studentCode") String studentCode,
                                      @RequestParam("text") String text,
                                      @RequestParam(value = "manualLevel", required = false) String manualLevel,
                                      @RequestParam(value = "file", required = false) MultipartFile file) throws Exception {
        String imagePath = null;
        if (file != null && !file.isEmpty()) {
            imagePath = ImageUploads.save(file, uploadDir, "postcards");
        }
        return letterService.ingest(user.getSchoolId(), studentCode, text, imagePath, manualLevel);
    }

    /** 投递前 AI 预检：不落库，返回 AI/规则融合研判天气、理由与证据 */
    @PostMapping("/assess")
    public Map<String, Object> assess(@RequestBody Map<String, String> body) {
        return letterService.preview(body.get("text"));
    }

    /** 老师人工调整已投递信件的天气（危机干预中与督导复核中的信件有防绕过限制） */
    @PostMapping("/letters/{id}/risk-level")
    public Map<String, Object> adjustRiskLevel(@PathVariable Long id, @RequestBody Map<String, String> body,
                                              @RequestAttribute("currentUser") AppUser user) {
        return letterService.adjustRiskLevel(id, body.get("level"), body.get("reason"), user);
    }

    /** 一键拍照识信：真实视觉大模型手写文字识别（图片仅在内存转 base64 送识别，不额外落盘；文字由老师核对后再投递入库） */
    @PostMapping("/ocr")
    public Map<String, Object> ocr(@RequestParam(value = "file", required = false) MultipartFile file) throws Exception {
        String ext = ImageUploads.validate(file);
        if ("gif".equals(ext)) throw new IllegalArgumentException("拍照识文请使用 JPG / PNG / WEBP 格式照片（不支持 GIF 动图）");
        if (!llmClient.isEnabled()) {
            throw new IllegalArgumentException("当前未检测到视觉大模型 API Key（DASHSCOPE_API_KEY），暂时无法自动识文，请手动输入信件内容");
        }
        String base64 = java.util.Base64.getEncoder().encodeToString(file.getBytes());
        String text = llmClient.recognizeLetterImage(base64, ImageUploads.mimeOfExt(ext));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("engine", llmClient.vlModelName());
        if (text == null) {
            m.put("text", "");
            m.put("ok", false);
            m.put("note", "识别服务本次响应超时，请点击「重新识别」重试，或手动输入信件内容。");
            return m;
        }
        if (text.isBlank()) {
            m.put("text", "");
            m.put("ok", false);
            m.put("note", "照片中未识别到清晰的文字，请让信纸铺满画面、避免逆光与阴影后重新拍照。");
            return m;
        }
        m.put("ok", true);
        m.put("text", text);
        m.put("note", "已识别 " + text.replaceAll("\\s+", "").length() + " 个字，请对照孩子原稿核对个别字迹后再投递（隐私信息会自动脱敏）。");
        return m;
    }

    @GetMapping("/letters")
    public List<Map<String, Object>> letters(@RequestAttribute("currentUser") AppUser user) {
        List<Map<String, Object>> list = letterMapper.findBySchool(user.getSchoolId());
        for (Map<String, Object> l : list) {
            l.put("weather", LetterService.weatherOf((String) l.get("riskLevel")));
            l.put("evidence", JsonUtil.readList((String) l.get("riskEvidence")));
            Reply r = replyMapper.findByLetter(((Number) l.get("id")).longValue());
            l.put("replyContent", r == null ? null : r.getContent());
            l.put("replyImagePath", r == null ? null : r.getImagePath());
            l.put("hasPdf", r != null);
        }
        effectivenessService.attachSchoolExtras(list);
        return list;
    }

    /** 孩子读信后的心情贴纸：回信寄出后由老师陪同孩子选择，一封信一条，重复录入即更新 */
    @PostMapping("/letters/{id}/feedback")
    public Map<String, Object> feedback(@PathVariable Long id, @RequestBody Map<String, String> body,
                                        @RequestAttribute("currentUser") AppUser user) {
        return effectivenessService.recordFeedback(id, body.get("mood"), body.get("note"), user);
    }

    /** 校方温和关怀提示（非病理化，不贴标签） */
    @GetMapping("/notices")
    public List<Map<String, Object>> notices(@RequestAttribute("currentUser") AppUser user) {
        List<Map<String, Object>> notices = new ArrayList<>();
        for (Map<String, Object> l : letterMapper.findBySchool(user.getSchoolId())) {
            String status = (String) l.get("status");
            if ("DELIVERED".equals(status) || "CLOSED".equals(status)) continue;
            String level = (String) l.get("riskLevel");
            if ("GREEN".equals(level)) continue;
            Map<String, Object> n = new LinkedHashMap<>();
            n.put("nickname", l.get("nickname"));
            n.put("anonymousCode", l.get("anonymousCode"));
            n.put("weather", LetterService.weatherOf(level));
            n.put("level", level);
            n.put("hint", switch (level) {
                case "RED" -> "紧急：督导师已接管，请确保该生身边有信任的老师陪伴，保持电话畅通。";
                case "ORANGE" -> "请心理负责老师在方便时与该生自然聊聊近况，避免公开特殊对待；督导师正在复核。";
                default -> "该生近期可能有些心事，日常里多一句自然的问候即可，无需特殊对待。";
            });
            notices.add(n);
        }
        return notices;
    }

    @GetMapping("/letters/{id}/pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable Long id, @RequestAttribute("currentUser") AppUser user) {
        Letter letter = letterMapper.findById(id);
        if (letter == null) throw new IllegalArgumentException("信件不存在");
        if (!user.getSchoolId().equals(letter.getSchoolId())) {
            throw new IllegalStateException("只能下载本校学生信件的回信信笺");
        }
        byte[] bytes = pdfService.replyPdf(id);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header("Content-Disposition", "attachment; filename=qingniao-reply-" + id + ".pdf")
                .body(bytes);
    }
}
