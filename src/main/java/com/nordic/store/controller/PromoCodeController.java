package com.nordic.store.controller;

import com.nordic.store.model.PromoCode;
import com.nordic.store.repository.PromoCodeRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/promocodes")
public class PromoCodeController {

    private final PromoCodeRepository promoCodeRepository;

    public PromoCodeController(PromoCodeRepository promoCodeRepository) {
        this.promoCodeRepository = promoCodeRepository;
    }

    @GetMapping("/validate")
    public ResponseEntity<?> validate(@RequestParam String code, @RequestParam BigDecimal amount) {
        PromoCode promo = promoCodeRepository.findByCodeIgnoreCase(code.trim()).orElse(null);
        if (promo == null || !promo.isActive()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Промокод не найден или неактивен"));
        }
        if (amount.compareTo(promo.getMinOrderAmount()) < 0) {
            return ResponseEntity.badRequest().body(Map.of(
                    "message", "Минимальная сумма заказа для промокода: " + promo.getMinOrderAmount() + " ₽"
            ));
        }
        BigDecimal discount = amount.multiply(BigDecimal.valueOf(promo.getDiscountPercent()))
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        return ResponseEntity.ok(Map.of(
                "code", promo.getCode(),
                "discountPercent", promo.getDiscountPercent(),
                "discountAmount", discount,
                "description", promo.getDescription() != null ? promo.getDescription() : ""
        ));
    }

    @GetMapping
    public List<PromoCode> getAll() {
        return promoCodeRepository.findAll();
    }

    @PostMapping
    public ResponseEntity<?> create(@RequestBody PromoCode promo) {
        if (promo.getCode() == null || promo.getCode().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Введите код промокода"));
        }
        promo.setCode(promo.getCode().trim().toUpperCase());
        return ResponseEntity.ok(promoCodeRepository.save(promo));
    }

    @PatchMapping("/{id}/toggle")
    public ResponseEntity<?> toggle(@PathVariable Long id) {
        return promoCodeRepository.findById(id).map(p -> {
            p.setActive(!p.isActive());
            return ResponseEntity.ok((Object) promoCodeRepository.save(p));
        }).orElse(ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@PathVariable Long id) {
        promoCodeRepository.deleteById(id);
        return ResponseEntity.ok(Map.of("deleted", true));
    }
}
