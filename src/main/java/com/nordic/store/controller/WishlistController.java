package com.nordic.store.controller;

import com.nordic.store.model.Product;
import com.nordic.store.model.User;
import com.nordic.store.model.WishlistItem;
import com.nordic.store.repository.ProductRepository;
import com.nordic.store.repository.WishlistRepository;
import jakarta.transaction.Transactional;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/wishlist")
public class WishlistController {

    private final WishlistRepository wishlistRepository;
    private final ProductRepository productRepository;

    public WishlistController(WishlistRepository wishlistRepository, ProductRepository productRepository) {
        this.wishlistRepository = wishlistRepository;
        this.productRepository = productRepository;
    }

    @GetMapping
    public List<Product> getWishlist(Authentication auth) {
        User user = (User) auth.getPrincipal();
        return wishlistRepository.findByUserIdOrderByCreatedAtDesc(user.getId())
                .stream()
                .map(WishlistItem::getProduct)
                .toList();
    }

    @PostMapping("/{productId}")
    @Transactional
    public ResponseEntity<?> toggleWishlist(@PathVariable Long productId, Authentication auth) {
        User user = (User) auth.getPrincipal();
        Optional<WishlistItem> existing = wishlistRepository.findByUserIdAndProductId(user.getId(), productId);

        if (existing.isPresent()) {
            wishlistRepository.delete(existing.get());
            return ResponseEntity.ok(Map.of("inWishlist", false));
        } else {
            Product product = productRepository.findById(productId)
                    .orElseThrow(() -> new IllegalArgumentException("Товар не найден"));
            wishlistRepository.save(new WishlistItem(user, product));
            return ResponseEntity.ok(Map.of("inWishlist", true));
        }
    }
}
