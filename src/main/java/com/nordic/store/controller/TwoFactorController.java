package com.nordic.store.controller;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;

@RestController
@RequestMapping("/api/2fa")
@SuppressWarnings({"unchecked", "rawtypes"})
public class TwoFactorController {

    private static final String BASE32_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final String BACKUP_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    @PersistenceContext
    private EntityManager entityManager;

    private final TransactionTemplate txTemplate;
    private final SecureRandom secureRandom = new SecureRandom();
    private volatile boolean tableReady = false;

    public TwoFactorController(PlatformTransactionManager txManager) {
        this.txTemplate = new TransactionTemplate(txManager);
    }

    @GetMapping("/status")
    public ResponseEntity getStatus(@RequestParam("email") final String rawEmail) {
        final String email = normalizeEmail(rawEmail);
        if (email.isEmpty()) {
            return ResponseEntity.ok(Map.of("enabled", false, "configured", false));
        }
        try {
            Object res = txTemplate.execute(new TransactionCallback() {
                public Object doInTransaction(TransactionStatus status) {
                    ensureTable();
                    List rows = entityManager.createNativeQuery(
                            "SELECT enabled FROM user_two_factor WHERE email = :email"
                    ).setParameter("email", email).getResultList();
                    if (rows.isEmpty()) {
                        return Map.of("enabled", false, "configured", false);
                    }
                    boolean enabled = toBool(rows.get(0));
                    return Map.of("enabled", enabled, "configured", true);
                }
            });
            return ResponseEntity.ok(res);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", rootMsg(e)));
        }
    }

    @PostMapping("/setup")
    public ResponseEntity setupTwoFactor(@RequestBody final Map body) {
        final String email = normalizeEmail(body.get("email"));
        if (email.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Укажите email аккаунта"));
        }
        try {
            final String secret = generateSecret();
            final String backupCode = generateBackupCode();

            txTemplate.execute(new TransactionCallback() {
                public Object doInTransaction(TransactionStatus status) {
                    ensureTable();
                    entityManager.createNativeQuery(
                            "INSERT INTO user_two_factor (email, secret, enabled, backup_code, updated_at) " +
                            "VALUES (:email, :secret, false, :backup, CURRENT_TIMESTAMP) " +
                            "ON CONFLICT (email) DO UPDATE SET secret = EXCLUDED.secret, enabled = false, " +
                            "backup_code = EXCLUDED.backup_code, updated_at = CURRENT_TIMESTAMP"
                    )
                    .setParameter("email", email)
                    .setParameter("secret", secret)
                    .setParameter("backup", backupCode)
                    .executeUpdate();
                    return null;
                }
            });

            String encEmail = URLEncoder.encode(email, StandardCharsets.UTF_8).replace("+", "%20");
            String issuer = "Nordic%20Tech%20Store";
            String otpauthUrl = "otpauth://totp/" + issuer + ":" + encEmail
                    + "?secret=" + secret + "&issuer=" + issuer
                    + "&algorithm=SHA1&digits=6&period=30";

            Map res = new LinkedHashMap();
            res.put("email", email);
            res.put("secret", secret);
            res.put("backupCode", backupCode);
            res.put("otpauthUrl", otpauthUrl);
            return ResponseEntity.ok(res);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", "Ошибка генерации 2FA: " + rootMsg(e)));
        }
    }

    @PostMapping("/enable")
    public ResponseEntity enableTwoFactor(@RequestBody final Map body) {
        final String email = normalizeEmail(body.get("email"));
        final String code = trimVal(body.get("code"));
        if (email.isEmpty() || code.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Введите 6-значный код из приложения"));
        }
        try {
            Object res = txTemplate.execute(new TransactionCallback() {
                public Object doInTransaction(TransactionStatus status) {
                    ensureTable();
                    List rows = entityManager.createNativeQuery(
                            "SELECT secret FROM user_two_factor WHERE email = :email"
                    ).setParameter("email", email).getResultList();
                    if (rows.isEmpty()) {
                        return Map.of("ok", false, "error", "Сначала сгенерируйте QR-код");
                    }
                    String secret = String.valueOf(rows.get(0));
                    if (!verifyTotp(secret, code)) {
                        return Map.of("ok", false, "error", "Неверный 6-значный код. Проверьте время на телефоне и попробуйте снова.");
                    }
                    entityManager.createNativeQuery(
                            "UPDATE user_two_factor SET enabled = true, updated_at = CURRENT_TIMESTAMP WHERE email = :email"
                    ).setParameter("email", email).executeUpdate();
                    return Map.of("ok", true, "enabled", true);
                }
            });
            Map map = (Map) res;
            if (!Boolean.TRUE.equals(map.get("ok"))) {
                return ResponseEntity.badRequest().body(map);
            }
            return ResponseEntity.ok(map);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", rootMsg(e)));
        }
    }

    @PostMapping("/verify")
    public ResponseEntity verifyCode(@RequestBody final Map body) {
        final String email = normalizeEmail(body.get("email"));
        final String code = trimVal(body.get("code"));
        if (email.isEmpty() || code.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("valid", false, "error", "Введите код 2FA"));
        }
        try {
            Object res = txTemplate.execute(new TransactionCallback() {
                public Object doInTransaction(TransactionStatus status) {
                    ensureTable();
                    List rows = entityManager.createNativeQuery(
                            "SELECT secret, enabled, backup_code FROM user_two_factor WHERE email = :email"
                    ).setParameter("email", email).getResultList();
                    if (rows.isEmpty()) {
                        return Map.of("valid", true);
                    }
                    Object[] row = (Object[]) rows.get(0);
                    String secret = row[0] != null ? String.valueOf(row[0]) : "";
                    boolean enabled = toBool(row[1]);
                    String backup = row[2] != null ? String.valueOf(row[2]) : "";
                    if (!enabled) {
                        return Map.of("valid", true);
                    }
                    if (verifyTotp(secret, code)) {
                        return Map.of("valid", true, "method", "totp");
                    }
                    if (!backup.isEmpty() && backup.equalsIgnoreCase(code.replace(" ", ""))) {
                        return Map.of("valid", true, "method", "backup");
                    }
                    return Map.of("valid", false, "error", "Неверный код 2FA или резервный код");
                }
            });
            Map map = (Map) res;
            if (!Boolean.TRUE.equals(map.get("valid"))) {
                return ResponseEntity.badRequest().body(map);
            }
            return ResponseEntity.ok(map);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("valid", false, "error", rootMsg(e)));
        }
    }

    @PostMapping("/disable")
    public ResponseEntity disableTwoFactor(@RequestBody final Map body) {
        final String email = normalizeEmail(body.get("email"));
        final String code = trimVal(body.get("code"));
        if (email.isEmpty() || code.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Для отключения введите текущий код 2FA или резервный код"));
        }
        try {
            Object res = txTemplate.execute(new TransactionCallback() {
                public Object doInTransaction(TransactionStatus status) {
                    ensureTable();
                    List rows = entityManager.createNativeQuery(
                            "SELECT secret, backup_code FROM user_two_factor WHERE email = :email"
                    ).setParameter("email", email).getResultList();
                    if (rows.isEmpty()) {
                        return Map.of("ok", true, "enabled", false);
                    }
                    Object[] row = (Object[]) rows.get(0);
                    String secret = row[0] != null ? String.valueOf(row[0]) : "";
                    String backup = row[1] != null ? String.valueOf(row[1]) : "";
                    boolean valid = verifyTotp(secret, code)
                            || (!backup.isEmpty() && backup.equalsIgnoreCase(code.replace(" ", "")));
                    if (!valid) {
                        return Map.of("ok", false, "error", "Неверный код подтверждения");
                    }
                    entityManager.createNativeQuery(
                            "UPDATE user_two_factor SET enabled = false, updated_at = CURRENT_TIMESTAMP WHERE email = :email"
                    ).setParameter("email", email).executeUpdate();
                    return Map.of("ok", true, "enabled", false);
                }
            });
            Map map = (Map) res;
            if (!Boolean.TRUE.equals(map.get("ok"))) {
                return ResponseEntity.badRequest().body(map);
            }
            return ResponseEntity.ok(map);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", rootMsg(e)));
        }
    }

    private void ensureTable() {
        if (tableReady) return;
        entityManager.createNativeQuery(
                "CREATE TABLE IF NOT EXISTS user_two_factor (" +
                "email VARCHAR(255) PRIMARY KEY, " +
                "secret VARCHAR(128) NOT NULL, " +
                "enabled BOOLEAN NOT NULL DEFAULT FALSE, " +
                "backup_code VARCHAR(64), " +
                "updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)"
        ).executeUpdate();
        tableReady = true;
    }

    private String generateSecret() {
        byte[] bytes = new byte[20];
        secureRandom.nextBytes(bytes);
        StringBuilder sb = new StringBuilder();
        int buffer = 0;
        int bitsLeft = 0;
        for (int i = 0; i < bytes.length; i++) {
            buffer = (buffer << 8) | (bytes[i] & 0xFF);
            bitsLeft += 8;
            while (bitsLeft >= 5) {
                bitsLeft -= 5;
                sb.append(BASE32_CHARS.charAt((buffer >> bitsLeft) & 0x1F));
            }
        }
        if (bitsLeft > 0) {
            sb.append(BASE32_CHARS.charAt((buffer << (5 - bitsLeft)) & 0x1F));
        }
        return sb.toString();
    }

    private String generateBackupCode() {
        StringBuilder sb = new StringBuilder("NORDIC-");
        for (int i = 0; i < 8; i++) {
            if (i == 4) sb.append('-');
            sb.append(BACKUP_CHARS.charAt(secureRandom.nextInt(BACKUP_CHARS.length())));
        }
        return sb.toString();
    }

    private boolean verifyTotp(String secret, String rawCode) {
        String digits = rawCode.replaceAll("[^0-9]", "");
        if (digits.length() != 6 || secret == null || secret.isEmpty()) return false;
        long currentStep = (System.currentTimeMillis() / 1000L) / 30L;
        for (long delta = -1; delta <= 1; delta++) {
            try {
                String expected = generateTotp(secret, currentStep + delta);
                if (MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), digits.getBytes(StandardCharsets.UTF_8))) {
                    return true;
                }
            } catch (Exception ignored) {
            }
        }
        return false;
    }

    private String generateTotp(String secret, long timeStep) throws Exception {
        byte[] key = base32Decode(secret);
        byte[] data = new byte[8];
        long val = timeStep;
        for (int i = 7; i >= 0; i--) {
            data[i] = (byte) (val & 0xFF);
            val >>>= 8;
        }
        Mac mac = Mac.getInstance("HmacSHA1");
        mac.init(new SecretKeySpec(key, "HmacSHA1"));
        byte[] hash = mac.doFinal(data);
        int offset = hash[hash.length - 1] & 0x0F;
        int binary = ((hash[offset] & 0x7F) << 24)
                | ((hash[offset + 1] & 0xFF) << 16)
                | ((hash[offset + 2] & 0xFF) << 8)
                | (hash[offset + 3] & 0xFF);
        int otp = binary % 1000000;
        return String.format("%06d", otp);
    }

    private byte[] base32Decode(String base32) {
        String clean = base32.toUpperCase().replaceAll("[^A-Z2-7]", "");
        byte[] out = new byte[(clean.length() * 5) / 8];
        int buffer = 0;
        int bitsLeft = 0;
        int idx = 0;
        for (int i = 0; i < clean.length(); i++) {
            int val = BASE32_CHARS.indexOf(clean.charAt(i));
            if (val < 0) continue;
            buffer = (buffer << 5) | val;
            bitsLeft += 5;
            if (bitsLeft >= 8) {
                bitsLeft -= 8;
                if (idx < out.length) {
                    out[idx++] = (byte) ((buffer >> bitsLeft) & 0xFF);
                }
            }
        }
        return out;
    }

    private boolean toBool(Object v) {
        if (v instanceof Boolean) return ((Boolean) v).booleanValue();
        return "true".equalsIgnoreCase(String.valueOf(v)) || "1".equals(String.valueOf(v));
    }

    private String normalizeEmail(Object o) {
        return o == null ? "" : String.valueOf(o).trim().toLowerCase();
    }

    private String trimVal(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    private String rootMsg(Throwable e) {
        Throwable r = e;
        while (r.getCause() != null) r = r.getCause();
        return r.getMessage() != null ? r.getMessage() : r.getClass().getSimpleName();
    }
}
