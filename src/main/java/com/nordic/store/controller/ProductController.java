package com.nordic.store.controller;

import com.nordic.store.model.Category;
import com.nordic.store.model.Product;
import com.nordic.store.repository.CategoryRepository;
import com.nordic.store.repository.ProductRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/products")
public class ProductController {

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;

    public ProductController(ProductRepository productRepository, CategoryRepository categoryRepository) {
        this.productRepository = productRepository;
        this.categoryRepository = categoryRepository;
    }

    @GetMapping
    public List<Product> getAll(
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) String brand,
            @RequestParam(required = false) BigDecimal minPrice,
            @RequestParam(required = false) BigDecimal maxPrice,
            @RequestParam(required = false, defaultValue = "false") boolean inStockOnly,
            @RequestParam(required = false, defaultValue = "false") boolean featuredOnly,
            @RequestParam(required = false) String search,
            @RequestParam(required = false, defaultValue = "newest") String sort
    ) {
        Long safeCategoryId = (categoryId != null) ? categoryId : 0L;
        String safeBrand = (brand != null) ? brand.trim() : "";
        BigDecimal safeMinPrice = (minPrice != null) ? minPrice : BigDecimal.ZERO;
        BigDecimal safeMaxPrice = (maxPrice != null) ? maxPrice : new BigDecimal("999999999999");
        String safeSearch = (search != null) ? search.trim() : "";

        List<Product> products = productRepository.searchCatalog(
                safeCategoryId, safeBrand, safeMinPrice, safeMaxPrice, inStockOnly, featuredOnly, safeSearch
        );

        return switch (sort) {
            case "price_asc" -> products.stream().sorted(Comparator.comparing(Product::getPrice)).toList();
            case "price_desc" -> products.stream().sorted(Comparator.comparing(Product::getPrice).reversed()).toList();
            case "rating" -> products.stream().sorted(Comparator.comparing(Product::getRating).reversed()).toList();
            default -> products.stream().sorted(Comparator.comparing(Product::getId).reversed()).toList();
        };
    }

    @GetMapping("/brands")
    public List<String> getBrands() {
        return productRepository.findDistinctBrands();
    }

    @GetMapping("/{id}")
    public ResponseEntity<Product> getById(@PathVariable Long id) {
        return productRepository.findById(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping
    public ResponseEntity<?> create(@RequestBody Map<String, Object> body) {
        try {
            Product product = new Product();
            applyFields(product, body, true);
            return ResponseEntity.ok(productRepository.save(product));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> update(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        return productRepository.findById(id).map(existing -> {
            try {
                applyFields(existing, body, false);
                return ResponseEntity.ok((Object) productRepository.save(existing));
            } catch (Exception e) {
                return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
            }
        }).orElse(ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@PathVariable Long id) {
        if (!productRepository.existsById(id)) {
            return ResponseEntity.notFound().build();
        }
        productRepository.deleteById(id);
        return ResponseEntity.ok(Map.of("deleted", true));
    }

    private void applyFields(Product p, Map<String, Object> body, boolean isCreate) {
        String title = String.valueOf(body.getOrDefault("title", "")).trim();
        if (title.isEmpty()) throw new IllegalArgumentException("Укажите название товара");
        p.setTitle(title);

        if (body.get("sku") != null && !String.valueOf(body.get("sku")).isBlank()) {
            p.setSku(String.valueOf(body.get("sku")).trim().toUpperCase());
        } else if (isCreate) {
            p.setSku("SKU-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase());
        }

        p.setDescription(body.get("description") != null ? String.valueOf(body.get("description")) : "");
        p.setSpecs(body.get("specs") != null ? String.valueOf(body.get("specs")) : "");
        p.setPrice(new BigDecimal(String.valueOf(body.get("price"))));

        if (body.get("oldPrice") != null && !String.valueOf(body.get("oldPrice")).isBlank()) {
            p.setOldPrice(new BigDecimal(String.valueOf(body.get("oldPrice"))));
        } else {
            p.setOldPrice(null);
        }

        p.setStock(Integer.parseInt(String.valueOf(body.getOrDefault("stock", 10))));
        p.setBrand(body.get("brand") != null && !String.valueOf(body.get("brand")).isBlank()
                ? String.valueOf(body.get("brand")).trim() : "Nordic");
        p.setFeatured(Boolean.parseBoolean(String.valueOf(body.getOrDefault("featured", false))));
        p.setImageUrl(body.get("imageUrl") != null && !String.valueOf(body.get("imageUrl")).isBlank()
                ? String.valueOf(body.get("imageUrl")).trim()
                : "https://images.unsplash.com/photo-1523275335684-37898b6baf30?auto=format&fit=crop&w=900&q=80");

        Long categoryId = Long.valueOf(String.valueOf(body.get("categoryId")));
        Category category = categoryRepository.findById(categoryId)
                .orElseThrow(() -> new IllegalArgumentException("Категория не найдена"));
        p.setCategory(category);
    }

    @PatchMapping("/{id}")
    public ResponseEntity<?> updateProductQuick(@PathVariable Long id, @RequestBody java.util.Map<String, Object> body) {
        return productRepository.findById(id).map(p -> {
            if (body.containsKey("price") && body.get("price") != null) {
                p.setPrice(new java.math.BigDecimal(String.valueOf(body.get("price"))));
            }
            if (body.containsKey("stock") && body.get("stock") != null) {
                p.setStock(Integer.parseInt(String.valueOf(body.get("stock"))));
            }
            if (body.containsKey("title") && body.get("title") != null) {
                p.setTitle(String.valueOf(body.get("title")).trim());
            }
            return ResponseEntity.ok(productRepository.save(p));
        }).orElseGet(() -> ResponseEntity.notFound().build());
    }

}
