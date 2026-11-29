package com.nordic.store.controller;

import com.nordic.store.model.Role;
import com.nordic.store.model.User;
import com.nordic.store.repository.UserRepository;
import com.nordic.store.security.JwtService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    @org.springframework.beans.factory.annotation.Autowired
    private com.nordic.store.service.EmailOtpService emailOtpService;

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AuthenticationManager authenticationManager;

    public AuthController(UserRepository userRepository, PasswordEncoder passwordEncoder,
                          JwtService jwtService, AuthenticationManager authenticationManager) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.authenticationManager = authenticationManager;
    }

    @PostMapping("/register")
    public ResponseEntity<?> register(@RequestBody Map<String, String> req) {
        String fullName = req.get("fullName");
        String email = req.get("email");
        String password = req.get("password");
        String phone = req.getOrDefault("phone", "");

        if (fullName == null || fullName.isBlank() || email == null || password == null || password.length() < 4) {
            return ResponseEntity.badRequest().body(Map.of("message", "Заполните все обязательные поля (пароль от 4 символов)"));
        }
        String normalizedEmail = email.trim().toLowerCase();
        if (userRepository.existsByEmail(normalizedEmail)) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "Этот email уже зарегистрирован"));
        }

        User user = new User(
                fullName.trim(),
                normalizedEmail,
                passwordEncoder.encode(password),
                phone.trim(),
                "",
                Role.ROLE_USER
        );
        userRepository.save(user);
        String token = jwtService.generateToken(user, user.getRole().name());

        return ResponseEntity.ok(Map.of("token", token, "user", toUserDto(user)));
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody Map<String, String> req) {
        try {
            String email = req.get("email").trim().toLowerCase();
            String password = req.get("password");

            authenticationManager.authenticate(new UsernamePasswordAuthenticationToken(email, password));
            User user = userRepository.findByEmail(email).orElseThrow();
            String token = jwtService.generateToken(user, user.getRole().name());

            return ResponseEntity.ok(Map.of("token", token, "user", toUserDto(user)));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Неверный email или пароль"));
        }
    }

    @GetMapping("/me")
    public ResponseEntity<?> me(Authentication auth) {
        if (auth == null || !(auth.getPrincipal() instanceof User user)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        User fresh = userRepository.findById(user.getId()).orElse(user);
        return ResponseEntity.ok(toUserDto(fresh));
    }

    @PutMapping("/profile")
    public ResponseEntity<?> updateProfile(@RequestBody Map<String, String> req, Authentication auth) {
        User principal = (User) auth.getPrincipal();
        User user = userRepository.findById(principal.getId()).orElseThrow();

        if (req.get("fullName") != null && !req.get("fullName").isBlank()) {
            user.setFullName(req.get("fullName").trim());
        }
        if (req.get("phone") != null) {
            user.setPhone(req.get("phone").trim());
        }
        if (req.get("defaultAddress") != null) {
            user.setDefaultAddress(req.get("defaultAddress").trim());
        }
        if (req.get("newPassword") != null && !req.get("newPassword").isBlank()) {
            if (req.get("newPassword").length() < 4) {
                return ResponseEntity.badRequest().body(Map.of("message", "Новый пароль должен быть не короче 4 символов"));
            }
            user.setPassword(passwordEncoder.encode(req.get("newPassword")));
        }
        userRepository.save(user);
        return ResponseEntity.ok(toUserDto(user));
    }

    private Map<String, Object> toUserDto(User u) {
        Map<String, Object> map = new HashMap<>();
        map.put("id", u.getId());
        map.put("fullName", u.getFullName());
        map.put("email", u.getEmail());
        map.put("phone", u.getPhone() != null ? u.getPhone() : "");
        map.put("defaultAddress", u.getDefaultAddress() != null ? u.getDefaultAddress() : "");
        map.put("role", u.getRole().name());
        return map;
    }

    @PostMapping("/send-code")
    public ResponseEntity<?> sendVerificationCode(@RequestBody Map<String, String> body) {
        String email = body.getOrDefault("email", "").trim().toLowerCase();
        String purpose = body.getOrDefault("purpose", "REGISTER").trim().toUpperCase();

        if (email.isBlank() || !email.contains("@") || !email.contains(".")) {
            return ResponseEntity.badRequest().body(Map.of("message", "Введите корректный email адрес"));
        }

        boolean exists = userRepository.findByEmail(email).isPresent();
        if ("REGISTER".equals(purpose) && exists) {
            return ResponseEntity.badRequest().body(Map.of("message", "Этот email уже зарегистрирован. Войдите или восстановите пароль."));
        }
        if ("RESET_PASSWORD".equals(purpose) && !exists) {
            return ResponseEntity.badRequest().body(Map.of("message", "Аккаунт с таким email не найден."));
        }

        return ResponseEntity.ok(emailOtpService.sendOtpCode(email, purpose));
    }

    @PostMapping("/verify-register")
    public ResponseEntity<?> verifyAndRegister(@RequestBody Map<String, String> body) {
        String fullName = body.getOrDefault("fullName", "").trim();
        String email = body.getOrDefault("email", "").trim().toLowerCase();
        String password = body.getOrDefault("password", "");
        String code = body.getOrDefault("code", "").trim();

        if (fullName.isBlank() || email.isBlank() || password.length() < 6) {
            return ResponseEntity.badRequest().body(Map.of("message", "Заполните имя, email и пароль (минимум 6 символов)"));
        }
        if (userRepository.findByEmail(email).isPresent()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Этот email уже зарегистрирован"));
        }
        if (!emailOtpService.verifyAndConsume(email, code, "REGISTER")) {
            return ResponseEntity.badRequest().body(Map.of("message", "Неверный или просроченный 6-значный код из письма"));
        }

        User user = new User();
        user.setFullName(fullName);
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode(password));
        user.setPhone(body.getOrDefault("phone", "+7 (700) 000-00-00").trim());
        user.setRole(com.nordic.store.model.Role.ROLE_USER);
        userRepository.save(user);

        String token = jwtService.generateToken(user, user.getRole().name());
        return ResponseEntity.ok(Map.of("token", token, "user", user));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<?> resetPasswordWithCode(@RequestBody Map<String, String> body) {
        String email = body.getOrDefault("email", "").trim().toLowerCase();
        String code = body.getOrDefault("code", "").trim();
        String newPassword = body.getOrDefault("newPassword", "");

        if (email.isBlank() || newPassword.length() < 6) {
            return ResponseEntity.badRequest().body(Map.of("message", "Введите email и новый пароль (минимум 6 символов)"));
        }

        User user = userRepository.findByEmail(email).orElse(null);
        if (user == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "Пользователь с таким email не найден"));
        }
        if (!emailOtpService.verifyAndConsume(email, code, "RESET_PASSWORD")) {
            return ResponseEntity.badRequest().body(Map.of("message", "Неверный или просроченный код восстановления"));
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        userRepository.save(user);
        return ResponseEntity.ok(Map.of("reset", true, "message", "Пароль успешно обновлён! Войдите с новым паролем."));
    }

}
