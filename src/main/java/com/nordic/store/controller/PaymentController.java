package com.nordic.store.controller;

import com.nordic.store.model.Order;
import com.nordic.store.model.OrderItem;
import com.nordic.store.model.Product;
import com.nordic.store.model.User;
import com.nordic.store.repository.OrderRepository;
import com.nordic.store.repository.ProductRepository;
import com.nordic.store.repository.UserRepository;
import com.nordic.store.service.TelegramService;
import jakarta.transaction.Transactional;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Year;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    private final OrderRepository orderRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;
    private final TelegramService telegramService;

    public PaymentController(OrderRepository orderRepository,
                             ProductRepository productRepository,
                             UserRepository userRepository,
                             TelegramService telegramService) {
        this.orderRepository = orderRepository;
        this.productRepository = productRepository;
        this.userRepository = userRepository;
        this.telegramService = telegramService;
    }

    private User resolveCurrentUser(Authentication auth) {
        if (auth == null || !auth.isAuthenticated()) {
            throw new IllegalStateException("Войдите в аккаунт для выполнения оплаты");
        }
        Object principal = auth.getPrincipal();
        if (principal instanceof User u) {
            return userRepository.findById(u.getId()).orElse(u);
        }
        String email = auth.getName();
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalStateException("Пользователь не найден: " + email));
    }

    @PostMapping("/pay")
    @Transactional
    public ResponseEntity<?> processPayment(@RequestBody Map<String, Object> body, Authentication auth) {
        try {
            User user = resolveCurrentUser(auth);
            if (body.get("orderId") == null) {
                return ResponseEntity.badRequest().body(Map.of("message", "Не передан номер заказа"));
            }
            Long orderId = Long.valueOf(String.valueOf(body.get("orderId")));
            String method = String.valueOf(body.getOrDefault("method", "CARD")).trim().toUpperCase();

            Order order = orderRepository.findById(orderId)
                    .orElseThrow(() -> new IllegalArgumentException("Заказ не найден"));

            if (order.getUser() != null && !order.getUser().getId().equals(user.getId())) {
                return ResponseEntity.status(403).body(Map.of("message", "Нет доступа к этому заказу"));
            }

            int code = ThreadLocalRandom.current().nextInt(100000, 999999);
            String txnId = "KASPI_QR".equals(method) ? "KSP-" + code : "TXN-" + code;

            if ("KASPI_QR".equals(method)) {
                String plan = String.valueOf(body.getOrDefault("kaspiPlan", "Kaspi Gold / QR")).trim();
                order.setPaymentMethod("Kaspi.kz (" + plan + ")");
                order.setPaymentStatus("ОПЛАЧЕНО • Kaspi.kz");
            } else if ("QR".equals(method)) {
                order.setPaymentMethod("Оплата по QR-коду");
                order.setPaymentStatus("ОПЛАЧЕНО (QR)");
            } else {
                String rawCard = String.valueOf(body.getOrDefault("cardNumber", "")).replaceAll("\\D", "");
                if (rawCard.length() < 12) {
                    return ResponseEntity.badRequest().body(Map.of("message", "Введите корректный номер карты"));
                }
                String last4 = rawCard.substring(rawCard.length() - 4);
                order.setPaymentMethod("Картой онлайн");
                order.setPaymentStatus("ОПЛАЧЕНО (•••• " + last4 + ")");
            }

            order.setTransactionId(txnId);
            if ("НОВЫЙ".equals(order.getStatus())) {
                order.setStatus("В ОБРАБОТКЕ");
            }

            Order paid = orderRepository.save(order);
            telegramService.notifyOrderPaid(paid);
            return ResponseEntity.ok(paid);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage() != null ? e.getMessage() : "Ошибка оплаты"));
        }
    }

    @PostMapping("/quick-kaspi")
    @Transactional
    public ResponseEntity<?> quickKaspiOrder(@RequestBody Map<String, Object> body, Authentication auth) {
        try {
            User user = resolveCurrentUser(auth);
            if (body.get("productId") == null) {
                return ResponseEntity.badRequest().body(Map.of("message", "Не выбран товар для оплаты"));
            }

            Long productId = Long.valueOf(String.valueOf(body.get("productId")));
            int qty = Math.max(1, Integer.parseInt(String.valueOf(body.getOrDefault("quantity", 1))));
            String plan = String.valueOf(body.getOrDefault("kaspiPlan", "Kaspi Gold / QR")).trim();

            Product product = productRepository.findById(productId)
                    .orElseThrow(() -> new IllegalArgumentException("Товар не найден"));

            if (product.getStock() < qty) {
                return ResponseEntity.badRequest().body(Map.of("message", "Товара нет в наличии на складе"));
            }

            product.setStock(product.getStock() - qty);
            productRepository.save(product);

            BigDecimal total = product.getPrice().multiply(BigDecimal.valueOf(qty));
            int code = ThreadLocalRandom.current().nextInt(100000, 999999);

            Order order = new Order();
            order.setUser(user);
            order.setOrderNumber("ORD-" + Year.now().getValue() + "-" + (1000 + orderRepository.count() + 1));
            order.setDeliveryAddress("Самовывоз: г. Алматы, пр. Аль-Фараби, 77/7 (Esentai)");
            order.setPhone("+7 (700) 100-20-30");
            order.setPaymentMethod("Kaspi.kz (" + plan + ")");
            order.setPaymentStatus("ОПЛАЧЕНО • Kaspi.kz");
            order.setTransactionId("KSP-" + code);
            order.setStatus("В ОБРАБОТКЕ");
            order.setTotalAmount(total);

            OrderItem item = new OrderItem();
            item.setOrder(order);
            item.setProduct(product);
            item.setQuantity(qty);
            item.setPriceAtPurchase(product.getPrice());
            order.getItems().add(item);

            Order saved = orderRepository.save(order);
            telegramService.notifyOrderPaid(saved);
            return ResponseEntity.ok(saved);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage() != null ? e.getMessage() : "Ошибка оплаты Kaspi.kz"));
        }
    }
}
