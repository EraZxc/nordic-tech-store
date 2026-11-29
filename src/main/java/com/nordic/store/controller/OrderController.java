package com.nordic.store.controller;

import com.nordic.store.model.*;
import com.nordic.store.repository.*;
import com.nordic.store.service.TelegramService;
import jakarta.transaction.Transactional;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Year;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderRepository orderRepository;
    private final ProductRepository productRepository;
    private final PromoCodeRepository promoCodeRepository;
    private final CategoryRepository categoryRepository;
    private final UserRepository userRepository;
    private final TelegramService telegramService;

    public OrderController(OrderRepository orderRepository, ProductRepository productRepository,
                           PromoCodeRepository promoCodeRepository, CategoryRepository categoryRepository,
                           UserRepository userRepository, TelegramService telegramService) {
        this.telegramService = telegramService;
        this.orderRepository = orderRepository;
        this.productRepository = productRepository;
        this.promoCodeRepository = promoCodeRepository;
        this.categoryRepository = categoryRepository;
        this.userRepository = userRepository;
    }

    @PostMapping
    @Transactional
    public ResponseEntity<?> createOrder(@RequestBody Map<String, Object> body, Authentication auth) {
        User principal = (User) auth.getPrincipal();
        User user = userRepository.findById(principal.getId()).orElse(principal);

        String address = String.valueOf(body.getOrDefault("deliveryAddress", "")).trim();
        String phone = String.valueOf(body.getOrDefault("phone", "")).trim();
        String paymentMethod = String.valueOf(body.getOrDefault("paymentMethod", "Картой онлайн")).trim();
        String comment = String.valueOf(body.getOrDefault("comment", "")).trim();
        String promoInput = body.get("promoCode") != null ? String.valueOf(body.get("promoCode")).trim() : "";

        if (address.isEmpty() || phone.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Укажите адрес доставки и контактный телефон"));
        }

        Object itemsObj = body.get("items");
        if (!(itemsObj instanceof List<?> rawItems) || rawItems.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Корзина пуста"));
        }

        Order order = new Order();
        order.setUser(user);
        order.setDeliveryAddress(address);
        order.setPhone(phone);
        order.setPaymentMethod(paymentMethod);
        order.setPaymentStatus(paymentMethod.contains("При получении") ? "ОПЛАТА ПРИ ПОЛУЧЕНИИ" : "ОЖИДАЕТ ОПЛАТЫ");
        order.setComment(comment);
        order.setStatus("НОВЫЙ");
        order.setOrderNumber("ORD-" + Year.now().getValue() + "-" + (1000 + orderRepository.count() + 1));

        BigDecimal subtotal = BigDecimal.ZERO;

        for (Object itemObj : rawItems) {
            if (!(itemObj instanceof Map<?, ?> raw)) continue;
            Long productId = Long.valueOf(String.valueOf(raw.get("productId")));
            int qty = Integer.parseInt(String.valueOf(raw.get("quantity")));

            Product product = productRepository.findById(productId)
                    .orElseThrow(() -> new IllegalArgumentException("Товар не найден: " + productId));

            if (product.getStock() < qty) {
                return ResponseEntity.badRequest()
                        .body(Map.of("message", "Недостаточно товара на складе: " + product.getTitle()));
            }

            product.setStock(product.getStock() - qty);
            productRepository.save(product);

            OrderItem item = new OrderItem();
            item.setOrder(order);
            item.setProduct(product);
            item.setQuantity(qty);
            item.setPriceAtPurchase(product.getPrice());
            order.getItems().add(item);

            subtotal = subtotal.add(product.getPrice().multiply(BigDecimal.valueOf(qty)));
        }

        BigDecimal discount = BigDecimal.ZERO;
        if (!promoInput.isEmpty()) {
            PromoCode promo = promoCodeRepository.findByCodeIgnoreCase(promoInput).orElse(null);
            if (promo != null && promo.isActive() && subtotal.compareTo(promo.getMinOrderAmount()) >= 0) {
                discount = subtotal.multiply(BigDecimal.valueOf(promo.getDiscountPercent()))
                        .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
                order.setPromoCode(promo.getCode());
            }
        }

        order.setDiscountAmount(discount);
        order.setTotalAmount(subtotal.subtract(discount).max(BigDecimal.ZERO));

        if (user.getDefaultAddress() == null || user.getDefaultAddress().isBlank()) {
            user.setDefaultAddress(address);
            userRepository.save(user);
        }

        Order saved = orderRepository.save(order);
        telegramService.notifyNewOrder(saved);
        return ResponseEntity.ok(saved);
    }

    @GetMapping("/my")
    public List<Order> getMyOrders(Authentication auth) {
        User user = (User) auth.getPrincipal();
        return orderRepository.findByUserIdOrderByCreatedAtDesc(user.getId());
    }

    @GetMapping("/all")
    public List<Order> getAllOrders() {
        return orderRepository.findAllByOrderByCreatedAtDesc();
    }

    @GetMapping("/stats")
    public Map<String, Object> getDashboardStats() {
        List<Order> allOrders = orderRepository.findAll();
        BigDecimal revenue = allOrders.stream()
                .filter(o -> !"ОТМЕНЁН".equals(o.getStatus()))
                .map(Order::getTotalAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        var categoryStats = categoryRepository.findAll().stream().map(c -> {
            Map<String, Object> m = new HashMap<>();
            m.put("name", c.getName());
            m.put("icon", c.getIcon());
            m.put("count", productRepository.countByCategoryId(c.getId()));
            return m;
        }).toList();

        return Map.of(
                "totalRevenue", revenue,
                "ordersCount", allOrders.size(),
                "productsCount", productRepository.count(),
                "usersCount", userRepository.count(),
                "lowStockCount", productRepository.countByStockLessThanEqual(5),
                "categoryStats", categoryStats
        );
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<?> updateStatus(@PathVariable Long id, @RequestBody Map<String, String> body) {
        return orderRepository.findById(id).map(order -> {
            order.setStatus(body.get("status"));
            Order saved = orderRepository.save(order);
            telegramService.notifyOrderStatusChanged(saved);
            return ResponseEntity.ok((Object) saved);
        }).orElse(ResponseEntity.notFound().build());
    }
}
