package com.nordic.store.config;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

@Configuration
@SuppressWarnings({"unchecked", "rawtypes"})
public class AdminProductGuardConfig implements WebMvcConfigurer {

    @PersistenceContext
    private EntityManager entityManager;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) throws Exception {
                String method = req.getMethod();
                if ("OPTIONS".equalsIgnoreCase(method)) return true;

                String uri = req.getRequestURI();
                if (uri == null) return true;

                // Отзывы о товарах доступны обычным пользователям
                if (uri.contains("/reviews")) return true;

                // Просмотр каталога доступен всем
                if (uri.startsWith("/api/products") && ("GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method))) {
                    return true;
                }

                // Всё остальное по указанным путям — только ADMIN
                if (isAdmin()) return true;

                res.setStatus(HttpServletResponse.SC_FORBIDDEN);
                res.setContentType("application/json;charset=UTF-8");
                res.getWriter().write("{\"error\":\"Доступ запрещён: изменять и удалять товары может только администратор\"}");
                return false;
            }
        }).addPathPatterns(
                "/api/admin/products/**",
                "/api/products",
                "/api/products/**",
                "/api/media/upload",
                "/api/media/config",
                "/api/admin/upload/**"
        );
    }

    private boolean isAdmin() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) return false;
        Object principal = auth.getPrincipal();
        if (principal == null || "anonymousUser".equals(String.valueOf(principal))) return false;

        if (auth.getAuthorities() != null) {
            for (Object gaObj : auth.getAuthorities()) {
                GrantedAuthority ga = (GrantedAuthority) gaObj;
                if (ga != null && ga.getAuthority() != null && ga.getAuthority().toUpperCase().contains("ADMIN")) {
                    return true;
                }
            }
        }

        String email = auth.getName();
        if (email != null && !email.trim().isEmpty()) {
            try {
                List rows = entityManager.createNativeQuery("SELECT role FROM users WHERE LOWER(email) = LOWER(:email)")
                        .setParameter("email", email.trim())
                        .getResultList();
                if (!rows.isEmpty() && rows.get(0) != null && String.valueOf(rows.get(0)).toUpperCase().contains("ADMIN")) {
                    return true;
                }
            } catch (Exception ignored) {
            }
            try {
                List users = entityManager.createQuery("SELECT u FROM User u WHERE LOWER(u.email) = LOWER(:email)")
                        .setParameter("email", email.trim())
                        .getResultList();
                if (!users.isEmpty()) {
                    Object role = users.get(0).getClass().getMethod("getRole").invoke(users.get(0));
                    if (role != null && String.valueOf(role).toUpperCase().contains("ADMIN")) {
                        return true;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return false;
    }
}
