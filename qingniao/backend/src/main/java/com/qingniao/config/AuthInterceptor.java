package com.qingniao.config;

import com.qingniao.entity.AppUser;
import com.qingniao.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
@RequiredArgsConstructor
public class AuthInterceptor implements HandlerInterceptor {

    private final AuthService authService;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) return true;
        String auth = request.getHeader("Authorization");
        String token = auth != null && auth.startsWith("Bearer ") ? auth.substring(7) : null;
        AppUser user = token == null ? null : authService.byToken(token);
        if (user == null) {
            response.setStatus(401);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"error\":\"未登录或登录已过期\"}");
            return false;
        }
        String path = request.getRequestURI();
        String required = path.startsWith("/api/school") ? "SCHOOL"
                : path.startsWith("/api/volunteer") ? "VOLUNTEER"
                : path.startsWith("/api/supervisor") ? "SUPERVISOR" : null;
        if (required != null && !required.equals(user.getRole())) {
            response.setStatus(403);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"error\":\"当前角色无权访问该端\"}");
            return false;
        }
        request.setAttribute("currentUser", user);
        return true;
    }
}