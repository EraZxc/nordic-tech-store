package com.nordic.store.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nordic.store.model.Order;
import com.nordic.store.model.OrderItem;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

@Service
public class TelegramService {

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    @Value("${telegram.bot.token:}")
    private String botToken;

    @Value("${telegram.chat.id:}")
    private String configuredChatId;

    private volatile String cachedChatId = "";

    public TelegramService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public boolean isTokenConfigured() {
        String clean = cleanToken();
        return !clean.isEmpty() && !clean.startsWith("ВСТАВЬТЕ_");
    }

    private String cleanToken() {
        return botToken == null ? "" : botToken.trim();
    }

    public String resolveChatId() {
        if (configuredChatId != null && !configuredChatId.trim().isEmpty()
                && !configuredChatId.trim().startsWith("ВСТАВЬТЕ_")) {
            return configuredChatId.trim();
        }
        if (!cachedChatId.isEmpty()) {
            return cachedChatId;
        }
        if (!isTokenConfigured()) {
            return "";
        }
        try {
            String url = "https://api.telegram.org/bot" + cleanToken() + "/getUpdates?limit=10";
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build();
            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            JsonNode root = objectMapper.readTree(res.body());
            JsonNode results = root.path("result");
            if (results.isArray()) {
                for (int i = results.size() - 1; i >= 0; i--) {
                    JsonNode item = results.get(i);
                    JsonNode chat = item.path("message").path("chat");
                    if (chat.isMissingNode() || chat.path("id").isMissingNode()) {
                        chat = item.path("my_chat_member").path("chat");
                    }
                    if (!chat.isMissingNode() && !chat.path("id").isMissingNode()) {
                        cachedChatId = chat.path("id").asText();
                        return cachedChatId;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    public Map<String, Object> getBotStatus() {
        Map<String, Object> status = new HashMap<>();
        boolean tokenOk = isTokenConfigured();
        status.put("tokenConfigured", tokenOk);
        if (!tokenOk) {
            status.put("connected", false);
            status.put("message", "Укажите telegram.bot.token в application.properties");
            return status;
        }
        try {
            String url = "https://api.telegram.org/bot" + cleanToken() + "/getMe";
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build();
            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            JsonNode root = objectMapper.readTree(res.body());
            if (root.path("ok").asBoolean(false)) {
                String username = root.path("result").path("username").asText("");
                String chatId = resolveChatId();
                status.put("connected", true);
                status.put("botUsername", "@" + username);
                status.put("chatId", chatId);
                status.put("chatReady", !chatId.isEmpty());
                return status;
            } else {
                status.put("connected", false);
                status.put("message", root.path("description").asText("Неверный токен бота"));
                return status;
            }
        } catch (Exception e) {
            status.put("connected", false);
            status.put("message", "Ошибка соединения с Telegram: " + e.getMessage());
            return status;
        }
    }

    public boolean sendHtmlMessage(String htmlText) {
        if (!isTokenConfigured()) return false;
        String chatId = resolveChatId();
        if (chatId.isEmpty()) return false;

        try {
            String url = "https://api.telegram.org/bot" + cleanToken() + "/sendMessage";
            Map<String, Object> payload = Map.of(
                    "chat_id", chatId,
                    "text", htmlText,
                    "parse_mode", "HTML"
            );
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofSeconds(10))
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload)))
                    .build();
            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            return res.statusCode() == 200;
        } catch (Exception ignored) {
            return false;
        }
    }

    public void notifyNewOrder(Order order) {
        StringBuilder sb = new StringBuilder();
        sb.append("🛍 <b>Новый заказ ").append(esc(order.getOrderNumber())).append("</b>\n\n");
        sb.append("👤 <b>Клиент:</b> ").append(esc(order.getUser().getFullName())).append("\n");
        sb.append("📞 <b>Телефон:</b> ").append(esc(order.getPhone())).append("\n");
        sb.append("📍 <b>Адрес:</b> ").append(esc(order.getDeliveryAddress())).append("\n");
        sb.append("💳 <b>Оплата:</b> ").append(esc(order.getPaymentMethod()))
          .append(" (").append(esc(order.getPaymentStatus())).append(")\n");
        if (order.getComment() != null && !order.getComment().isBlank()) {
            sb.append("💬 <b>Комментарий:</b> ").append(esc(order.getComment())).append("\n");
        }
        sb.append("\n<b>Состав заказа:</b>\n");
        for (OrderItem item : order.getItems()) {
            sb.append("• ").append(esc(item.getProduct().getTitle()))
              .append(" × ").append(item.getQuantity())
              .append(" — ").append(item.getPriceAtPurchase()).append(" ₽\n");
        }
        if (order.getPromoCode() != null && !order.getPromoCode().isBlank()) {
            sb.append("\n🏷 <b>Промокод:</b> ").append(esc(order.getPromoCode()))
              .append(" (-").append(order.getDiscountAmount()).append(" ₽)");
        }
        sb.append("\n💰 <b>Итого: ").append(order.getTotalAmount()).append(" ₽</b>");

        sendHtmlMessage(sb.toString());
    }

    public void notifyOrderPaid(Order order) {
        String msg = "✅ <b>Заказ оплачен!</b>\n\n"
                + "📦 <b>Заказ:</b> " + esc(order.getOrderNumber()) + "\n"
                + "🧾 <b>Чек:</b> <code>" + esc(order.getTransactionId()) + "</code>\n"
                + "💳 <b>Способ:</b> " + esc(order.getPaymentStatus()) + "\n"
                + "💰 <b>Сумма:</b> " + order.getTotalAmount() + " ₽\n"
                + "📌 <b>Новый статус:</b> " + esc(order.getStatus());
        sendHtmlMessage(msg);
    }

    public void notifyOrderStatusChanged(Order order) {
        String msg = "🔄 <b>Обновлён статус заказа " + esc(order.getOrderNumber()) + "</b>\n"
                + "👤 Клиент: " + esc(order.getUser().getFullName()) + "\n"
                + "📌 Статус: <b>" + esc(order.getStatus()) + "</b>";
        sendHtmlMessage(msg);
    }

    private String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
