package com.nordic.store.controller;

import com.nordic.store.service.TelegramService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/telegram")
public class TelegramController {

    private final TelegramService telegramService;

    public TelegramController(TelegramService telegramService) {
        this.telegramService = telegramService;
    }

    @GetMapping("/status")
    public ResponseEntity<?> getStatus() {
        return ResponseEntity.ok(telegramService.getStatus());
    }

    @PostMapping("/config")
    public ResponseEntity<?> updateConfig(@RequestBody Map<String, String> body) {
        telegramService.updateConfig(body.get("botToken"), body.get("chatId"));
        return ResponseEntity.ok(telegramService.getStatus());
    }

    @PostMapping("/test")
    public ResponseEntity<?> sendTest() {
        if (telegramService.sendTestMessage()) {
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "message", "Тестовое сообщение отправлено в Telegram"
            ));
        }
        return ResponseEntity.badRequest().body(Map.of(
                "success", false,
                "message", "Не удалось отправить сообщение. Проверьте Bot Token и Chat ID."
        ));
    }
}
