package com.nordic.store.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nordic.store.model.Order;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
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

    @PostConstruct
    public void init() {
        if (botToken != null && !botToken.isBlank() && (chatId == null || chatId.isBlank())) {
            autoDetectChatId();
        }
    }

    public synchronized boolean autoDetectChatId() {
        if (botToken == null || botToken.isBlank()) return false;
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.telegram.org/bot" + botToken + "/getUpdates"))
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode root = objectMapper.readTree(response.body());
            if (response.statusCode() == 200 && root.path("ok").asBoolean(false)) {
                JsonNode results = root.path("result");
                for (int i = results.size() - 1; i >= 0; i--) {
                    JsonNode item = results.get(i);
                    JsonNode chat = item.path("message").path("chat");
                    if (chat.isMissingNode()) chat = item.path("edited_message").path("chat");
                    if (chat.isMissingNode()) chat = item.path("my_chat_member").path("chat");
                    if (!chat.path("id").isMissingNode()) {
                        this.chatId = chat.path("id").asText();
                        return true;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    public synchronized void updateConfig(String newToken, String newChatId) {
        if (newToken != null && !newToken.isBlank()) {
            this.botToken = newToken.trim();
        }
        if (newChatId != null && !newChatId.isBlank()) {
            this.chatId = newChatId.trim();
        } else if (this.chatId == null || this.chatId.isBlank()) {
            autoDetectChatId();
        }
    }

    public Map<String, Object> getStatus() {
        if ((chatId == null || chatId.isBlank()) && botToken != null && !botToken.isBlank()) {
            autoDetectChatId();
        }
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
        String text = "✅ <b>NORDIC TECH STORE — ТЕСТ СВЯЗИ</b>\n"
                + "━━━━━━━━━━━━━━━━━━━━\n"
                + "📌 <b>Статус бота:</b> Активен (автоподключение)\n"
                + "📦 <b>Пример карточки заказа:</b> <code>#ORD-TEST-01</code>\n"
                + "💳 <b>Оплата:</b> Kaspi.kz — ✅ Подтверждена\n"
                + "🚚 <b>Доставка:</b> Алматы, пр. Аль-Фараби 77/8\n"
                + "━━━━━━━━━━━━━━━━━━━━\n"
                + "Уведомления о заказах и оплатах работают исправно.";
        return sendMessage(text);
    }

    public void notifyNewOrder(Order order) {
        if (order == null) return;
        sendMessage(buildDetailedOrderCard("🛒 <b>НОВЫЙ ЗАКАЗ</b>", order));
    }

    public void notifyPaymentConfirmed(Order order) {
        if (order == null) return;
        sendMessage(buildDetailedOrderCard("💳 <b>ОПЛАТА ПОДТВЕРЖДЕНА</b>", order));
    }

    public void notifyOrderStatusChanged(Order order) {
        if (order == null) return;
        String rawStatus = readProp(order, "getStatus", "getOrderStatus");
        String header = statusHeaderIcon(rawStatus) + " <b>СТАТУС ЗАКАЗА ОБНОВЛЁН</b>";
        sendMessage(buildDetailedOrderCard(header, order));
    }

    public void notifyNewOrder(Object orderId, String customerName, String contact, String itemsSummary, String totalFormatted) {
        String text = "🛒 <b>НОВЫЙ ЗАКАЗ #" + escapeHtml(String.valueOf(orderId)) + "</b>\n"
                + "━━━━━━━━━━━━━━━━━━━━\n"
                + "👤 <b>Клиент:</b> " + escapeHtml(customerName) + "\n"
                + "📞 <b>Контакт:</b> " + escapeHtml(contact) + "\n"
                + "📦 <b>Состав:</b>\n" + escapeHtml(itemsSummary) + "\n"
                + "━━━━━━━━━━━━━━━━━━━━\n"
                + "💰 <b>Итого:</b> " + escapeHtml(totalFormatted);
        sendMessage(text);
    }

    public void notifyPaymentConfirmed(Object orderId, String paymentMethod, String totalFormatted) {
        String text = "💳 <b>ОПЛАТА ПОДТВЕРЖДЕНА — #" + escapeHtml(String.valueOf(orderId)) + "</b>\n"
                + "Способ: " + escapeHtml(paymentMethod) + "\n"
                + "Сумма: <b>" + escapeHtml(totalFormatted) + "</b>";
        sendMessage(text);
    }

    public void notifyOrderStatusChanged(Object orderId, String newStatus) {
        String text = statusHeaderIcon(newStatus) + " <b>СТАТУС ЗАКАЗА #" + escapeHtml(String.valueOf(orderId)) + "</b>\n"
                + "Новый статус: <b>" + escapeHtml(translateStatus(newStatus)) + "</b>";
        sendMessage(text);
    }

    private String buildDetailedOrderCard(String titleLine, Order order) {
        String orderNum = firstNonBlank(readProp(order, "getOrderNumber"), readProp(order, "getId"), "—");
        String statusRaw = readProp(order, "getStatus", "getOrderStatus");
        String payStatusRaw = readProp(order, "getPaymentStatus");
        String payMethodRaw = readProp(order, "getPaymentMethod");
        String txId = readProp(order, "getTransactionId", "getKaspiReference");

        Object userObj = invokeRaw(order, "getUser");
        String customerName = firstNonBlank(
                readProp(order, "getCustomerName"),
                readProp(userObj, "getName", "getFullName", "getUsername"),
                "Покупатель"
        );
        String email = firstNonBlank(
                readProp(order, "getCustomerEmail"),
                readProp(userObj, "getEmail")
        );
        String phone = firstNonBlank(
                readProp(order, "getPhone", "getCustomerPhone"),
                readProp(userObj, "getPhone"),
                "Не указан"
        );
        String city = readProp(order, "getCity");
        String address = readProp(order, "getDeliveryAddress", "getAddress");
        String comment = readProp(order, "getComment", "getNotes");

        StringBuilder sb = new StringBuilder();
        sb.append(titleLine).append(" <code>#").append(escapeHtml(orderNum)).append("</code>\n");
        sb.append("━━━━━━━━━━━━━━━━━━━━\n");

        sb.append("📌 <b>Статус заказа:</b> ").append(escapeHtml(translateStatus(statusRaw))).append("\n");
        if (payStatusRaw != null && !payStatusRaw.isBlank()) {
            sb.append("💵 <b>Статус оплаты:</b> ").append(escapeHtml(translatePaymentStatus(payStatusRaw))).append("\n");
        }
        if (payMethodRaw != null && !payMethodRaw.isBlank()) {
            sb.append("💳 <b>Способ оплаты:</b> ").append(escapeHtml(translatePaymentMethod(payMethodRaw))).append("\n");
        }
        if (txId != null && !txId.isBlank()) {
            sb.append("🧾 <b>Чек / Транзакция:</b> <code>").append(escapeHtml(txId)).append("</code>\n");
        }

        sb.append("\n👤 <b>Покупатель:</b> ").append(escapeHtml(customerName)).append("\n");
        sb.append("📞 <b>Телефон:</b> ").append(escapeHtml(phone)).append("\n");
        if (email != null && !email.isBlank()) {
            sb.append("✉️ <b>Email:</b> ").append(escapeHtml(email)).append("\n");
        }
        String fullAddress = "";
        if (city != null && !city.isBlank()) fullAddress += city;
        if (address != null && !address.isBlank()) {
            fullAddress += (fullAddress.isEmpty() ? "" : ", ") + address;
        }
        if (!fullAddress.isBlank()) {
            sb.append("📍 <b>Доставка:</b> ").append(escapeHtml(fullAddress)).append("\n");
        }
        if (comment != null && !comment.isBlank()) {
            sb.append("💬 <b>Комментарий:</b> ").append(escapeHtml(comment)).append("\n");
        }

        String itemsBlock = buildItemsBlock(order);
        if (!itemsBlock.isBlank()) {
            sb.append("\n📦 <b>Состав заказа:</b>\n").append(itemsBlock);
        }

        sb.append("━━━━━━━━━━━━━━━━━━━━\n");
        String promoCode = readProp(order, "getPromoCode");
        Object discountObj = invokeRaw(order, "getDiscountAmount");
        if (discountObj != null) {
            double disc = toDouble(discountObj);
            if (disc > 0) {
                sb.append("🏷 <b>Скидка");
                if (promoCode != null && !promoCode.isBlank()) {
                    sb.append(" (").append(escapeHtml(promoCode)).append(")");
                }
                sb.append(":</b> -").append(formatMoney(disc)).append("\n");
            }
        }

        Object totalObj = invokeRaw(order, "getTotalAmount");
        if (totalObj == null) totalObj = invokeRaw(order, "getTotalPrice");
        if (totalObj != null) {
            sb.append("💰 <b>Итого:</b> <b>").append(formatMoney(toDouble(totalObj))).append("</b>\n");
        }

        String timeStr = formatOrderTime(invokeRaw(order, "getCreatedAt"));
        sb.append("🕒 <i>").append(timeStr).append("</i>");

        return sb.toString();
    }

    private String buildItemsBlock(Order order) {
        try {
            Object rawItems = invokeRaw(order, "getItems");
            if (!(rawItems instanceof Collection<?> items) || items.isEmpty()) {
                return "";
            }
            StringBuilder list = new StringBuilder();
            int index = 1;
            for (Object item : items) {
                Object product = invokeRaw(item, "getProduct");
                String title = firstNonBlank(
                        readProp(item, "getProductName", "getName", "getTitle"),
                        readProp(product, "getName", "getTitle"),
                        "Товар #" + index
                );
                String qtyStr = firstNonBlank(readProp(item, "getQuantity", "getCount"), "1");
                int qty = 1;
                try { qty = Integer.parseInt(qtyStr); } catch (Exception ignored) {}

                Object unitPriceObj = invokeRaw(item, "getPrice");
                if (unitPriceObj == null) unitPriceObj = invokeRaw(product, "getPrice");
                Object subtotalObj = invokeRaw(item, "getSubtotal");

                double lineSum = 0.0;
                if (subtotalObj != null) {
                    lineSum = toDouble(subtotalObj);
                } else if (unitPriceObj != null) {
                    lineSum = toDouble(unitPriceObj) * qty;
                }

                list.append(index).append(". ").append(escapeHtml(title))
                        .append(" × <b>").append(qty).append("</b>");
                if (lineSum > 0) {
                    list.append(" — ").append(formatMoney(lineSum));
                }
                list.append("\n");
                index++;
            }
            return list.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private String translateStatus(String raw) {
        if (raw == null || raw.isBlank()) return "Новый";
        return switch (raw.trim().toUpperCase()) {
            case "NEW", "CREATED" -> "🆕 Новый";
            case "PENDING" -> "⏳ Ожидает обработки";
            case "CONFIRMED" -> "✅ Подтверждён";
            case "PAID" -> "💳 Оплачен";
            case "PROCESSING" -> "⚙️ В сборке";
            case "SHIPPED" -> "🚚 Передан в доставку";
            case "DELIVERED" -> "🏁 Доставлен";
            case "CANCELLED", "CANCELED" -> "❌ Отменён";
            default -> raw;
        };
    }

    private String translatePaymentStatus(String raw) {
        if (raw == null || raw.isBlank()) return "—";
        return switch (raw.trim().toUpperCase()) {
            case "PAID", "COMPLETED", "SUCCEEDED" -> "✅ Оплачен";
            case "PENDING", "UNPAID", "WAITING" -> "⏳ Ожидает оплаты";
            case "FAILED" -> "❌ Ошибка оплаты";
            case "REFUNDED" -> "↩️ Возврат";
            default -> raw;
        };
    }

    private String translatePaymentMethod(String raw) {
        if (raw == null || raw.isBlank()) return "—";
        return switch (raw.trim().toUpperCase()) {
            case "KASPI", "KASPI_QR", "KASPI_PAY" -> "Kaspi.kz";
            case "CARD", "STRIPE" -> "Банковская карта";
            case "CASH" -> "Наличными при получении";
            default -> raw;
        };
    }

    private String statusHeaderIcon(String raw) {
        if (raw == null) return "🔄";
        return switch (raw.trim().toUpperCase()) {
            case "CONFIRMED" -> "✅";
            case "PROCESSING" -> "⚙️";
            case "SHIPPED" -> "🚚";
            case "DELIVERED" -> "🏁";
            case "CANCELLED", "CANCELED" -> "❌";
            default -> "🔄";
        };
    }

    private String formatMoney(double amount) {
        DecimalFormatSymbols symbols = new DecimalFormatSymbols(Locale.US);
        symbols.setGroupingSeparator(' ');
        DecimalFormat df = new DecimalFormat("#,##0", symbols);
        return df.format(Math.round(amount)) + " ₸";
    }

    private String formatOrderTime(Object createdAtObj) {
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
        if (createdAtObj instanceof LocalDateTime ldt) {
            return ldt.format(fmt);
        }
        return LocalDateTime.now().format(fmt);
    }

    private double toDouble(Object val) {
        if (val instanceof BigDecimal bd) return bd.doubleValue();
        if (val instanceof Number n) return n.doubleValue();
        try {
            return Double.parseDouble(String.valueOf(val));
        } catch (Exception e) {
            return 0.0;
        }
    }

    public boolean sendMessage(String htmlText) {
        if (botToken == null || botToken.isBlank()) {
            return false;
        }
        if (chatId == null || chatId.isBlank()) {
            autoDetectChatId();
        }
        if (chatId == null || chatId.isBlank()) {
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

    private Object invokeRaw(Object target, String methodName) {
        if (target == null) return null;
        try {
            Method m = target.getClass().getMethod(methodName);
            return m.invoke(target);
        } catch (Exception ignored) {
            return null;
        }
    }

    private String readProp(Object target, String... methodNames) {
        if (target == null) return null;
        for (String name : methodNames) {
            Object val = invokeRaw(target, name);
            if (val != null) {
                String s = String.valueOf(val).trim();
                if (!s.isEmpty()) return s;
            }
        }
        return null;
    }

    private String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) return v;
        }
        return "";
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
