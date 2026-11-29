package com.nordic.store.service;

import com.nordic.store.model.VerificationCode;
import com.nordic.store.repository.VerificationCodeRepository;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class EmailOtpService {

    private final VerificationCodeRepository codeRepository;

    @Autowired(required = false)
    private JavaMailSender mailSender;

    @Value("${spring.mail.username:}")
    private String mailUsername;

    @Value("${spring.mail.password:}")
    private String mailPassword;

    public EmailOtpService(VerificationCodeRepository codeRepository) {
        this.codeRepository = codeRepository;
    }

    public boolean isSmtpConfigured() {
        String u = mailUsername == null ? "" : mailUsername.trim();
        String p = mailPassword == null ? "" : mailPassword.trim();
        return !u.isEmpty() && !u.startsWith("ВСТАВЬТЕ_")
                && !p.isEmpty() && !p.startsWith("ВСТАВЬТЕ_");
    }

    public Map<String, Object> sendOtpCode(String rawEmail, String purpose) {
        String email = rawEmail.trim().toLowerCase();
        String code = String.valueOf(ThreadLocalRandom.current().nextInt(100000, 999999));

        VerificationCode vc = new VerificationCode();
        vc.setEmail(email);
        vc.setCode(code);
        vc.setPurpose(purpose);
        vc.setExpiresAt(LocalDateTime.now().plusMinutes(10));
        vc.setUsed(false);
        codeRepository.save(vc);

        Map<String, Object> res = new HashMap<>();
        res.put("sent", true);
        res.put("email", email);

        if (isSmtpConfigured() && mailSender != null) {
            try {
                MimeMessage mime = mailSender.createMimeMessage();
                MimeMessageHelper helper = new MimeMessageHelper(mime, "UTF-8");
                helper.setFrom(mailUsername.trim(), "NORDIC TECH");
                helper.setTo(email);
                boolean isReset = "RESET_PASSWORD".equals(purpose);
                helper.setSubject(isReset
                        ? "NORDIC TECH — Код восстановления пароля: " + code
                        : "NORDIC TECH — Код подтверждения регистрации: " + code);

                String title = isReset ? "Восстановление пароля" : "Подтверждение регистрации";
                String subtitle = isReset
                        ? "Вы запросили сброс пароля для вашего аккаунта NORDIC TECH."
                        : "Используйте этот 6-значный код для завершения регистрации в магазине NORDIC TECH.";

                String htmlBody = "<div style='font-family:Arial,sans-serif;max-width:480px;margin:0 auto;background:#0B0D10;color:#FFFFFF;padding:32px;border-radius:18px;border:1px solid #1F242D;'>"
                        + "<div style='font-size:18px;font-weight:800;letter-spacing:1px;margin-bottom:20px;'>✦ NORDIC TECH</div>"
                        + "<h2 style='margin:0 0 10px;font-size:22px;'>" + title + "</h2>"
                        + "<p style='color:#9CA3AF;font-size:14px;line-height:1.5;margin:0 0 24px;'>" + subtitle + "</p>"
                        + "<div style='background:#14181F;border:1px solid #2ED573;border-radius:14px;padding:18px;text-align:center;margin-bottom:20px;'>"
                        + "<div style='font-size:32px;font-weight:800;letter-spacing:8px;color:#2ED573;'>" + code + "</div>"
                        + "</div>"
                        + "<p style='color:#6B7280;font-size:12px;margin:0;'>Код действителен 10 минут. Если вы не запрашивали код, просто проигнорируйте это письмо.</p>"
                        + "</div>";

                helper.setText(htmlBody, true);
                mailSender.send(mime);

                res.put("smtpSent", true);
                res.put("message", "6-значный код отправлен на " + email);
                return res;
            } catch (Exception e) {
                System.out.println("[NORDIC MAIL ERROR] " + e.getMessage() + " | OTP CODE for " + email + ": " + code);
                res.put("smtpSent", false);
                res.put("devCode", code);
                res.put("message", "Ошибка SMTP (" + e.getMessage() + "). Тестовый код: " + code);
                return res;
            }
        }

        System.out.println("==========================================");
        System.out.println("[NORDIC TECH OTP] Email: " + email + " | Purpose: " + purpose + " | CODE: " + code);
        System.out.println("==========================================");
        res.put("smtpSent", false);
        res.put("devCode", code);
        res.put("message", "SMTP не настроен — код сгенерирован локально: " + code);
        return res;
    }

    public boolean verifyAndConsume(String rawEmail, String rawCode, String purpose) {
        if (rawEmail == null || rawCode == null) return false;
        String email = rawEmail.trim().toLowerCase();
        String code = rawCode.trim();

        var opt = codeRepository.findTopByEmailIgnoreCaseAndPurposeAndUsedFalseOrderByIdDesc(email, purpose);
        if (opt.isEmpty()) return false;

        VerificationCode vc = opt.get();
        if (vc.getExpiresAt().isBefore(LocalDateTime.now())) {
            return false;
        }
        if (!vc.getCode().equals(code)) {
            return false;
        }
        vc.setUsed(true);
        codeRepository.save(vc);
        return true;
    }
}
