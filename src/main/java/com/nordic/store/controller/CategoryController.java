package com.nordic.store.controller;

import com.nordic.store.model.Category;
import com.nordic.store.repository.CategoryRepository;
import com.nordic.store.repository.ProductRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/categories")
public class CategoryController {

    private final CategoryRepository categoryRepository;
    private final ProductRepository productRepository;

    public CategoryController(CategoryRepository categoryRepository, ProductRepository productRepository) {
        this.categoryRepository = categoryRepository;
        this.productRepository = productRepository;
    }

    @GetMapping
    public List<Map<String, Object>> getAll() {
        return categoryRepository.findAllByOrderBySortOrderAscIdAsc().stream().map(cat -> {
            Map<String, Object> dto = new HashMap<>();
            dto.put("id", cat.getId());
            dto.put("name", cat.getName());
            dto.put("slug", cat.getSlug());
            dto.put("description", cat.getDescription());
            dto.put("icon", cat.getIcon());
            dto.put("sortOrder", cat.getSortOrder());
            dto.put("productCount", productRepository.countByCategoryId(cat.getId()));
            return dto;
        }).toList();
    }

    @PostMapping
    public ResponseEntity<?> create(@RequestBody Category category) {
        if (category.getName() == null || category.getName().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Название категории обязательно"));
        }
        if (categoryRepository.existsByNameIgnoreCase(category.getName().trim())) {
            return ResponseEntity.badRequest().body(Map.of("message", "Категория с таким названием уже существует"));
        }
        category.setName(category.getName().trim());
        if (category.getSlug() == null || category.getSlug().isBlank()) {
            category.setSlug("cat-" + UUID.randomUUID().toString().substring(0, 8));
        }
        if (category.getIcon() == null || category.getIcon().isBlank()) {
            category.setIcon("📦");
        }
        return ResponseEntity.ok(categoryRepository.save(category));
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> update(@PathVariable Long id, @RequestBody Category updated) {
        return categoryRepository.findById(id).map(existing -> {
            existing.setName(updated.getName());
            existing.setDescription(updated.getDescription());
            if (updated.getIcon() != null && !updated.getIcon().isBlank()) {
                existing.setIcon(updated.getIcon());
            }
            if (updated.getSortOrder() != null) {
                existing.setSortOrder(updated.getSortOrder());
            }
            return ResponseEntity.ok((Object) categoryRepository.save(existing));
        }).orElse(ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@PathVariable Long id) {
        if (productRepository.countByCategoryId(id) > 0) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Нельзя удалить категорию, пока в ней есть товары"));
        }
        categoryRepository.deleteById(id);
        return ResponseEntity.ok(Map.of("deleted", true));
    }
}
