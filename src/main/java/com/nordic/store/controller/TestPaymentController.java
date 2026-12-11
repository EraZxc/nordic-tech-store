package com.nordic.store.controller;

import com.nordic.store.model.Order;
import com.nordic.store.repository.OrderRepository;
import com.nordic.store.service.TelegramService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/test-payment")
public class TestPaymentController {

    private final OrderRepository orderRepository;
    private final TelegramService telegramService;

    public TestPaymentController(OrderRepository orderRepository, TelegramService telegramService) {
        this.orderRepository = orderRepository;
        this.telegramService = telegramService;
    }

    @PostMapping("/pay")
    public ResponseEntity<?> processTestPayment(@RequestBody Map<String, Object> body) {
        String orderNumber = body.get("orderNumber") != null ? String.valueOf(body.get("orderNumber")).trim() : "";
        Long orderId = null;
        if (body.get("orderId") != null) {
            try {
                orderId = Long.parseLong(String.valueOf(body.get("orderId")).trim());
            } catch (NumberFormatException ignored) {
            }
        }

        Order targetOrder = null;
        if (orderId != null) {
            targetOrder = orderRepository.findById(orderId).orElse(null);
        }
        if (targetOrder == null && !orderNumber.isEmpty()) {
            List<Order> all = orderRepository.findAll();
            for (Order o : all) {
                String num = readString(o, "getOrderNumber");
                if (orderNumber.equalsIgnoreCase(num)) {
                    targetOrder = o;
                    break;
                }
            }
        }

        if (targetOrder == null) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Заказ не найден (" + (orderNumber.isEmpty() ? orderId : orderNumber) + ")"
            ));
        }

        String method = body.get("paymentMethod") != null
                ? String.valueOf(body.get("paymentMethod")).trim()
                : "Банковская карта";
        String cardLast4 = body.get("cardLast4") != null
                ? String.valueOf(body.get("cardLast4")).trim()
                : "";

        String methodLabel = !cardLast4.isEmpty()
                ? method + " •••• " + cardLast4
                : method;

        String txId = "TEST-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        // Обновляем поля заказа вне зависимости от точной сигнатуры сущности Order
        invokeSetter(targetOrder, "setPaymentStatus", "PAID");
        invokeSetter(targetOrder, "setPaymentMethod", methodLabel);
        invokeSetter(targetOrder, "setTransactionId", txId);

        String currentStatus = readString(targetOrder, "getStatus");
        if (currentStatus == null || currentStatus.isBlank()
                || "NEW".equalsIgnoreCase(currentStatus)
                || "PENDING".equalsIgnoreCase(currentStatus)
                || "CREATED".equalsIgnoreCase(currentStatus)) {
            invokeSetter(targetOrder, "setStatus", "PROCESSING");
        }

        Order saved = orderRepository.save(targetOrder);
        if (telegramService != null) {
            telegramService.notifyPaymentConfirmed(saved);
        }

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("orderNumber", readString(saved, "getOrderNumber"));
        resp.put("status", readString(saved, "getStatus"));
        resp.put("paymentStatus", readString(saved, "getPaymentStatus"));
        resp.put("paymentMethod", methodLabel);
        resp.put("transactionId", txId);
        return ResponseEntity.ok(resp);
    }

    private String readString(Object obj, String getter) {
        if (obj == null) return null;
        try {
            Method m = obj.getClass().getMethod(getter);
            Object val = m.invoke(obj);
            return val != null ? String.valueOf(val) : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private void invokeSetter(Object obj, String setter, String value) {
        if (obj == null) return;
        try {
            Method m = obj.getClass().getMethod(setter, String.class);
            m.invoke(obj, value);
        } catch (Exception ignored) {
        }
    }
}
