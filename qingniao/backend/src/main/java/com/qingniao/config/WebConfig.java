package com.qingniao.config;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Paths;

@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

    private final AuthInterceptor authInterceptor;

    @Value("${qingniao.upload-dir}")
    private String uploadDir;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/api/**")
                .excludePathPatterns("/api/auth/login");
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOriginPatterns("http://localhost:*", "http://127.0.0.1:*")
                .allowedMethods("*")
                .allowedHeaders("*");
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        try {
            java.nio.file.Files.createDirectories(Paths.get(uploadDir));
            java.nio.file.Files.createDirectories(Paths.get(uploadDir, "photos"));
            java.nio.file.Files.createDirectories(Paths.get(uploadDir, "postcards"));
        } catch (Exception ignored) {
        }
        String abs = Paths.get(uploadDir).toAbsolutePath().normalize().toUri().toString();
        if (!abs.endsWith("/")) abs = abs + "/";
        registry.addResourceHandler("/uploads/**")
                .addResourceLocations(abs)
                .setCachePeriod(3600);
    }
}