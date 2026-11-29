package com.nordic.store.controller;

import com.nordic.store.model.Product;
import com.nordic.store.model.ProductReview;
import com.nordic.store.model.User;
import com.nordic.store.repository.ProductRepository;
import com.nordic.store.repository.ProductReviewRepository;
import jakarta.transaction.Transactional;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/products/{productId}/reviews")
public class ReviewController {

    private final ProductReviewRepository reviewRepository;
    private final ProductRepository productRepository;

    public ReviewController(ProductReviewRepository reviewRepository, ProductRepository productRepository) {
        this.reviewRepository = reviewRepository;
        this.productRepository = productRepository;
    }

    @GetMapping
    public List<ProductReview> getProductReviews(@PathVariable Long productId) {
        return reviewRepository.findByProductIdOrderByCreatedAtDesc(productId);
    }

    @PostMapping
    @Transactional
    public ResponseEntity<?> addReview(@PathVariable Long productId,
                                       @RequestBody Map<String, Object> body,
                                       Authentication auth) {
        User user = (User) auth.getPrincipal();
        Product product = productRepository.findById(productId)
                .orElseThrow(() -> new IllegalArgumentException("Товар не найден"));

        int rating = Integer.parseInt(String.valueOf(body.getOrDefault("rating", 5)));
        rating = Math.max(1, Math.min(5, rating));
        String comment = String.valueOf(body.getOrDefault("comment", "")).trim();
        if (comment.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Напишите текст отзыва"));
        }

        ProductReview review = reviewRepository.save(new ProductReview(product, user, rating, comment));

        List<ProductReview> all = reviewRepository.findByProductIdOrderByCreatedAtDesc(productId);
        double avg = all.stream().mapToInt(ProductReview::getRating).average().orElse(5.0);
        product.setRating(Math.round(avg * 10.0) / 10.0);
        product.setReviewsCount(all.size());
        productRepository.save(product);

        return ResponseEntity.ok(review);
    }
}
