
package com.nordic.store.controller;

import com.nordic.store.service.TelegramService;

import com.nordic.store.model.Order;
import com.nordic.store.model.OrderItem;
import com.nordic.store.model.Product;
import com.nordic.store.model.User;
import com.nordic.store.repository.OrderRepository;
import com.nordic.store.repository.ProductRepository;
import com.nordic.store.repository.UserRepository;
import jakarta.transaction.Transactional;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Year;
import java.util.Map;

@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    private final OrderRepository orderRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;

    private final TelegramService telegramService;

    public PaymentController(OrderRepository orderRepository,
                             ProductRepository productRepository,
                             UserRepository userRepository, TelegramService telegramService) {
        this.telegramService = telegramService;
        this.orderRepository = orderRepository;
        this.productRepository = productRepository;
        this.userRepository = userRepository;
    }

    private User resolveCurrentUser(Authentication auth) {
        if (auth == null || !auth.isAuthenticated()) {
            throw new IllegalStateException("Войдите в аккаунт для оформления заказа");
        }

        Object principal = auth.getPrincipal();

        if (principal instanceof User user) {
            return userRepository.findById(user.getId()).orElse(user);
        }

        return userRepository.findByEmail(auth.getName())
                .orElseThrow(() -> new IllegalStateException("Пользователь не найден"));
    }

    @PostMapping("/pay")
    @Transactional
    public ResponseEntity<?> processPayment(
            @RequestBody Map<String, Object> body,
            Authentication auth) {

        try {
            User user = resolveCurrentUser(auth);

            if (body.get("orderId") == null) {
                return ResponseEntity.badRequest()
                        .body(Map.of("message", "Не передан номер заказа"));
            }

            Long orderId = Long.valueOf(String.valueOf(body.get("orderId")));

            String method = String.valueOf(
                    body.getOrDefault("method", "KASPI_QR")
            ).trim().toUpperCase();

            Order order = orderRepository.findById(orderId)
                    .orElseThrow(() -> new IllegalArgumentException("Заказ не найден"));

            if (order.getUser() == null ||
                    !order.getUser().getId().equals(user.getId())) {
                return ResponseEntity.status(403)
                        .body(Map.of("message", "Нет доступа к этому заказу"));
            }

            if (method.equals("KASPI_QR")) {
                String plan = String.valueOf(
                        body.getOrDefault("kaspiPlan", "Kaspi Gold / QR")
                );

                order.setPaymentMethod("Kaspi.kz (" + plan + ")");

            } else if (method.equals("QR")) {
                order.setPaymentMethod("Оплата по QR-коду (демо)");

            } else {
                order.setPaymentMethod("Картой онлайн (демо)");
            }

            // Пока нет подключения к платёжному провайдеру,
            // заказ не может считаться оплаченным.
            order.setPaymentStatus("ОЖИДАЕТ ОПЛАТЫ");
            order.setTransactionId(null);

            Order saved = orderRepository.save(order);
        telegramService.notifyPaymentConfirmed(order);

            return ResponseEntity.ok(saved);

        } catch (Exception e) {
            return ResponseEntity.badRequest().body(
                    Map.of("message",
                            e.getMessage() != null ? e.getMessage() : "Ошибка оформления оплаты")
            );
        }
    }

    @PostMapping("/quick-kaspi")
    @Transactional
    public ResponseEntity<?> quickKaspiOrder(
            @RequestBody Map<String, Object> body,
            Authentication auth) {

        try {
            User user = resolveCurrentUser(auth);

            if (body.get("productId") == null) {
                return ResponseEntity.badRequest()
                        .body(Map.of("message", "Не выбран товар"));
            }

            Long productId = Long.valueOf(String.valueOf(body.get("productId")));

            int qty = Math.max(1, Integer.parseInt(
                    String.valueOf(body.getOrDefault("quantity", 1))
            ));

            String plan = String.valueOf(
                    body.getOrDefault("kaspiPlan", "Kaspi Gold / QR")
            ).trim();

            Product product = productRepository.findById(productId)
                    .orElseThrow(() -> new IllegalArgumentException("Товар не найден"));

            if (product.getStock() < qty) {
                return ResponseEntity.badRequest()
                        .body(Map.of("message", "Недостаточно товара на складе"));
            }

            // Не списываем товар: оплата ещё не подтверждена.
            BigDecimal total = product.getPrice()
                    .multiply(BigDecimal.valueOf(qty));

            Order order = new Order();
            order.setUser(user);

            order.setOrderNumber(
                    "ORD-" + Year.now().getValue() + "-" +
                            (1000 + orderRepository.count() + 1)
            );

            order.setDeliveryAddress(
                    "Самовывоз: г. Алматы, пр. Аль-Фараби, 77/7 (Esentai)"
            );

            order.setPhone("+7 (700) 100-20-30");
            order.setPaymentMethod("Kaspi.kz (" + plan + ")");
            order.setPaymentStatus("ОЖИДАЕТ ОПЛАТЫ");
            order.setTransactionId(null);
            order.setStatus("НОВЫЙ");
            order.setTotalAmount(total);
            order.setDiscountAmount(BigDecimal.ZERO);

            OrderItem item = new OrderItem();
            item.setOrder(order);
            item.setProduct(product);
            item.setQuantity(qty);
            item.setPriceAtPurchase(product.getPrice());

            order.getItems().add(item);

            Order saved = orderRepository.save(order);
        telegramService.notifyPaymentConfirmed(order);

            return ResponseEntity.ok(saved);

        } catch (Exception e) {
            return ResponseEntity.badRequest().body(
                    Map.of("message",
                            e.getMessage() != null ? e.getMessage() : "Ошибка создания заказа")
            );
        }
    }
}
