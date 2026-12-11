package com.nordic.store.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class TelegramService {

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    private volatile String botToken;
    private volatile String chatId;

    public TelegramService(
            ObjectMapper objectMapper,
            @Value("${telegram.bot.token:}") String botToken,
            @Value("${telegram.chat.id:}") String chatId) {
        this.objectMapper = objectMapper;
        this.botToken = botToken != null ? botToken.trim() : "";
        this.chatId = chatId != null ? chatId.trim() : "";
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public synchronized void updateConfig(String newToken, String newChatId) {
        if (newToken != null && !newToken.isBlank()) {
            this.botToken = newToken.trim();
        }
        if (newChatId != null && !newChatId.isBlank()) {
            this.chatId = newChatId.trim();
        }
    }

    public Map<String, Object> getStatus() {
        Map<String, Object> status = new LinkedHashMap<>();
        boolean tokenSet = botToken != null && !botToken.isBlank();
        boolean chatSet = chatId != null && !chatId.isBlank();

        status.put("configured", tokenSet && chatSet);
        status.put("chatId", chatSet ? chatId : "");
        status.put("maskedToken", tokenSet ? maskToken(botToken) : "");

        if (!tokenSet) {
            status.put("connected", false);
            status.put("botUsername", null);
            return status;
        }

        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.telegram.org/bot" + botToken + "/getMe"))
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode root = objectMapper.readTree(response.body());

            if (response.statusCode() == 200 && root.path("ok").asBoolean(false)) {
                status.put("connected", true);
                status.put("botUsername", root.path("result").path("username").asText(""));
            } else {
                status.put("connected", false);
                status.put("error", root.path("description").asText("Ошибка авторизации бота"));
            }
        } catch (Exception e) {
            status.put("connected", false);
            status.put("error", e.getMessage());
        }

        return status;
    }

    public boolean sendTestMessage() {
        String text = "✅ <b>NORDIC TECH STORE</b>\n"
                + "Telegram-бот подключён и готов принимать уведомления о заказах.";
        return sendMessage(text);
    }

    public void notifyNewOrder(Object orderId, String customerName, String contact, String itemsSummary, String totalFormatted) {
        String text = "🛒 <b>Новый заказ #" + escapeHtml(String.valueOf(orderId)) + "</b>\n"
                + "👤 Клиент: " + escapeHtml(customerName) + "\n"
                + "📞 Контакт: " + escapeHtml(contact) + "\n"
                + "📦 Состав:\n" + escapeHtml(itemsSummary) + "\n"
                + "💰 Итого: <b>" + escapeHtml(totalFormatted) + "</b>";
        sendMessage(text);
    }

    public void notifyPaymentConfirmed(Object orderId, String paymentMethod, String totalFormatted) {
        String text = "💳 <b>Оплата подтверждена — заказ #" + escapeHtml(String.valueOf(orderId)) + "</b>\n"
                + "Способ: " + escapeHtml(paymentMethod) + "\n"
                + "Сумма: <b>" + escapeHtml(totalFormatted) + "</b>";
        sendMessage(text);
    }

    public void notifyOrderStatusChanged(Object orderId, String newStatus) {
        String text = "🔄 <b>Статус заказа #" + escapeHtml(String.valueOf(orderId)) + " обновлён</b>\n"
                + "Новый статус: <b>" + escapeHtml(newStatus) + "</b>";
        sendMessage(text);
    }

    public boolean sendMessage(String htmlText) {
        if (botToken == null || botToken.isBlank() || chatId == null || chatId.isBlank()) {
            return false;
        }
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("chat_id", chatId);
            payload.put("text", htmlText);
            payload.put("parse_mode", "HTML");

            String jsonBody = objectMapper.writeValueAsString(payload);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.telegram.org/bot" + botToken + "/sendMessage"))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode root = objectMapper.readTree(response.body());
            return response.statusCode() == 200 && root.path("ok").asBoolean(false);
        } catch (Exception e) {
            System.err.println("Telegram sendMessage error: " + e.getMessage());
            return false;
        }
    }

    private String maskToken(String token) {
        if (token.length() <= 10) return "****";
        return token.substring(0, 6) + "..." + token.substring(token.length() - 4);
    }

    private String escapeHtml(String text) {
        if (text == null) return "";
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
