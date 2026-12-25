package com.qingniao.controller;

import com.qingniao.entity.AppUser;
import com.qingniao.service.EffectivenessService;
import com.qingniao.service.SafetyTestService;
import com.qingniao.service.SupervisorService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/supervisor")
@RequiredArgsConstructor
public class SupervisorController {

    private final SupervisorService supervisorService;
    private final SafetyTestService safetyTestService;
    private final EffectivenessService effectivenessService;

    @GetMapping("/dashboard")
    public Map<String, Object> dashboard() {
        return supervisorService.dashboard();
    }

    /** 成效与 SLA 看板：孩子心情贴纸回暖率、回信准时率、橙灯复核与危机接管时效 */
    @GetMapping("/effectiveness")
    public Map<String, Object> effectiveness() {
        return effectivenessService.effectiveness();
    }

    @PostMapping("/crisis/{id}/ack")
    public Map<String, Object> ack(@PathVariable Long id, @RequestAttribute("currentUser") AppUser user) {
        supervisorService.ack(id, user);
        return Map.of("ok", true);
    }

    @PostMapping("/crisis/{id}/reveal")
    public Map<String, Object> reveal(@PathVariable Long id, @RequestAttribute("currentUser") AppUser user) {
        return supervisorService.revealIdentity(id, user);
    }

    @PostMapping("/crisis/{id}/sop")
    public Map<String, Object> sop(@PathVariable Long id, @RequestBody Map<String, Object> body,
                                   @RequestAttribute("currentUser") AppUser user) {
        Object idx = body.get("index");
        if (!(idx instanceof Number n)) throw new IllegalArgumentException("缺少有效的 SOP 步骤序号");
        supervisorService.updateSop(id, n.intValue(), Boolean.TRUE.equals(body.get("done")), user);
        return Map.of("ok", true);
    }

    @PostMapping("/crisis/{id}/resolve")
    public Map<String, Object> resolve(@PathVariable Long id, @RequestBody Map<String, String> body,
                                       @RequestAttribute("currentUser") AppUser user) {
        supervisorService.resolve(id, body.getOrDefault("notes", ""), user);
        return Map.of("ok", true);
    }

    @PostMapping("/letters/{id}/review")
    public Map<String, Object> reviewOrange(@PathVariable Long id, @RequestBody Map<String, Object> body,
                                            @RequestAttribute("currentUser") AppUser user) {
        supervisorService.reviewOrange(id, Boolean.TRUE.equals(body.get("escalate")), user);
        return Map.of("ok", true);
    }

    /** 督导人工调整信件天气（晴空/薄雾/阵雨/雷暴），危机个案改判自动结案恢复双盲并全程留痕 */
    @PostMapping("/letters/{id}/risk-level")
    public Map<String, Object> adjustRiskLevel(@PathVariable Long id, @RequestBody Map<String, String> body,
                                              @RequestAttribute("currentUser") AppUser user) {
        return supervisorService.letterServiceAdjust(id, body.get("level"), body.get("reason"), user);
    }

    @GetMapping("/sampling")
    public List<Map<String, Object>> sampling() {
        return supervisorService.sampling();
    }

    @PostMapping("/replies/{id}/comment")
    public Map<String, Object> comment(@PathVariable Long id, @RequestBody Map<String, String> body) {
        supervisorService.commentReply(id, body.get("comment"));
        return Map.of("ok", true);
    }

    /** 红蓝对抗安全实测报告（120 组模拟测试集） */
    @GetMapping("/safety-report")
    public Map<String, Object> safetyReport() {
        return safetyTestService.run();
    }
}