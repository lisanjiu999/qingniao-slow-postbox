package com.qingniao.controller;

import com.qingniao.entity.AppUser;
import com.qingniao.service.VolunteerService;
import com.qingniao.util.ImageUploads;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

@RestController
@RequestMapping("/api/volunteer")
public class VolunteerController {

    private final VolunteerService volunteerService;

    @Value("${qingniao.upload-dir}")
    private String uploadDir;

    public VolunteerController(VolunteerService volunteerService) {
        this.volunteerService = volunteerService;
    }

    @GetMapping("/pool")
    public Map<String, Object> pool(@RequestAttribute("currentUser") AppUser user) {
        return volunteerService.pool(user);
    }

    @PostMapping("/letters/{id}/claim")
    public Map<String, Object> claim(@PathVariable Long id, @RequestAttribute("currentUser") AppUser user) {
        volunteerService.claim(id, user);
        return Map.of("ok", true);
    }

    @GetMapping("/letters/{id}/workspace")
    public Map<String, Object> workspace(@PathVariable Long id, @RequestAttribute("currentUser") AppUser user) {
        return volunteerService.workspace(id, user);
    }

    /** AI 督导行内预审（不入库，实时批注） */
    @PostMapping("/review")
    public Map<String, Object> review(@RequestBody(required = false) Map<String, String> body) {
        return volunteerService.review(body == null ? null : body.get("content"));
    }

    /** 志愿者回信附带照片/手绘小画上传，返回可展示与提交的 URL */
    @PostMapping("/photos")
    public Map<String, Object> uploadPhoto(@RequestParam("file") MultipartFile file) throws Exception {
        return Map.of("url", ImageUploads.save(file, uploadDir, "photos"));
    }

    @PostMapping("/letters/{id}/reply")
    public Map<String, Object> reply(@PathVariable Long id, @RequestBody Map<String, Object> body,
                                     @RequestAttribute("currentUser") AppUser user) {
        String content = body.get("content") instanceof String s ? s : null;
        int revisions = body.get("revisionCount") instanceof Number n ? n.intValue() : 0;
        Object img = body.get("imagePath");
        return volunteerService.submitReply(id, content, revisions, img instanceof String s ? s : null, user);
    }

    @GetMapping("/profile")
    public Map<String, Object> profile(@RequestAttribute("currentUser") AppUser user) {
        return volunteerService.profile(user);
    }
}
