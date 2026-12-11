package com.nordic.store.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/product-meta")
@SuppressWarnings({"unchecked", "rawtypes"})
public class ProductMetaController {

    @PersistenceContext
    private EntityManager entityManager;

    private final TransactionTemplate txTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private volatile boolean tableReady = false;

    public ProductMetaController(PlatformTransactionManager txManager) {
        this.txTemplate = new TransactionTemplate(txManager);
    }

    @GetMapping
    public ResponseEntity getAllMeta() {
        try {
            Object res = txTemplate.execute(new TransactionCallback() {
                public Object doInTransaction(TransactionStatus status) {
                    ensureTable();
                    List rows = entityManager.createNativeQuery(
                            "SELECT product_id, colors_json, specs_json FROM product_meta"
                    ).getResultList();
                    Map result = new LinkedHashMap();
                    for (Object obj : rows) {
                        Object[] row = (Object[]) obj;
                        String pid = String.valueOf(row[0]);
                        Map item = new LinkedHashMap();
                        item.put("colors", parseList(row[1]));
                        item.put("specs", parseList(row[2]));
                        result.put(pid, item);
                    }
                    return result;
                }
            });
            return ResponseEntity.ok(res);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", rootMsg(e)));
        }
    }

    @PutMapping("/{productId}")
    public ResponseEntity saveMeta(@PathVariable("productId") final Long productId, @RequestBody final Map body) {
        if (!isAdmin()) {
            return ResponseEntity.status(403).body(Map.of("error", "Доступно только администратору"));
        }
        try {
            final String colorsJson = objectMapper.writeValueAsString(
                    body.get("colors") instanceof List ? body.get("colors") : Collections.emptyList()
            );
            final String specsJson = objectMapper.writeValueAsString(
                    body.get("specs") instanceof List ? body.get("specs") : Collections.emptyList()
            );

            txTemplate.execute(new TransactionCallback() {
                public Object doInTransaction(TransactionStatus status) {
                    ensureTable();
                    entityManager.createNativeQuery(
                            "INSERT INTO product_meta (product_id, colors_json, specs_json, updated_at) " +
                            "VALUES (:pid, :colors, :specs, CURRENT_TIMESTAMP) " +
                            "ON CONFLICT (product_id) DO UPDATE SET " +
                            "colors_json = EXCLUDED.colors_json, specs_json = EXCLUDED.specs_json, updated_at = CURRENT_TIMESTAMP"
                    )
                    .setParameter("pid", productId)
                    .setParameter("colors", colorsJson)
                    .setParameter("specs", specsJson)
                    .executeUpdate();
                    return null;
                }
            });

            Map res = new LinkedHashMap();
            res.put("productId", productId);
            res.put("colors", parseList(colorsJson));
            res.put("specs", parseList(specsJson));
            return ResponseEntity.ok(res);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", rootMsg(e)));
        }
    }

    private void ensureTable() {
        if (tableReady) return;
        entityManager.createNativeQuery(
                "CREATE TABLE IF NOT EXISTS product_meta (" +
                "product_id BIGINT PRIMARY KEY, " +
                "colors_json TEXT, " +
                "specs_json TEXT, " +
                "updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)"
        ).executeUpdate();
        tableReady = true;
    }

    private List parseList(Object raw) {
        if (raw == null) return Collections.emptyList();
        String s = String.valueOf(raw).trim();
        if (s.isEmpty()) return Collections.emptyList();
        try {
            return objectMapper.readValue(s, List.class);
        } catch (Exception e) {
            return Collections.emptyList();
        }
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
        }
        return false;
    }

    private String rootMsg(Throwable e) {
        Throwable r = e;
        while (r.getCause() != null) r = r.getCause();
        return r.getMessage() != null ? r.getMessage() : r.getClass().getSimpleName();
    }
}
