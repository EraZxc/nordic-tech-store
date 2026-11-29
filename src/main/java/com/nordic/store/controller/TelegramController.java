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
    public Map<String, Object> getStatus() {
        return telegramService.getBotStatus();
    }

    @PostMapping("/test")
    public ResponseEntity<?> sendTest() {
        Map<String, Object> status = telegramService.getBotStatus();
        if (!Boolean.TRUE.equals(status.get("tokenConfigured"))) {
            return ResponseEntity.badRequest().body(Map.of(
                    "message", "Токен бота не указан в application.properties (telegram.bot.token)"
            ));
        }
        String chatId = telegramService.resolveChatId();
        if (chatId.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of(
                    "message", "Откройте вашего бота в Telegram и нажмите /start, чтобы система автоматически определила ваш Chat ID"
            ));
        }
        boolean sent = telegramService.sendHtmlMessage(
                "✦ <b>NORDIC TECH</b>\nTelegram-уведомления успешно подключены! Сюда будут приходить новые заказы и чеки об оплате."
        );
        if (!sent) {
            return ResponseEntity.badRequest().body(Map.of("message", "Не удалось отправить сообщение в Telegram"));
        }
        return ResponseEntity.ok(Map.of(
                "sent", true,
                "chatId", chatId,
                "message", "Тестовое сообщение отправлено в Telegram (Chat ID: " + chatId + ")"
        ));
    }
}
