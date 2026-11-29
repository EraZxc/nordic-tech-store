package com.nordic.store.repository;

import com.nordic.store.model.Product;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.math.BigDecimal;
import java.util.List;

public interface ProductRepository extends JpaRepository<Product, Long> {
    @Query("""
        SELECT p FROM Product p
        WHERE (:categoryId = 0L OR p.category.id = :categoryId)
          AND (:brand = '' OR LOWER(p.brand) = LOWER(:brand))
          AND p.price >= :minPrice
          AND p.price <= :maxPrice
          AND (:inStockOnly = false OR p.stock > 0)
          AND (:featuredOnly = false OR p.featured = true)
          AND (:search = '' OR LOWER(p.title) LIKE LOWER(CONCAT('%', :search, '%'))
               OR LOWER(p.brand) LIKE LOWER(CONCAT('%', :search, '%'))
               OR LOWER(p.sku) LIKE LOWER(CONCAT('%', :search, '%'))
               OR LOWER(p.description) LIKE LOWER(CONCAT('%', :search, '%')))
        """)
    List<Product> searchCatalog(
            @Param("categoryId") Long categoryId,
            @Param("brand") String brand,
            @Param("minPrice") BigDecimal minPrice,
            @Param("maxPrice") BigDecimal maxPrice,
            @Param("inStockOnly") boolean inStockOnly,
            @Param("featuredOnly") boolean featuredOnly,
            @Param("search") String search
    );

    @Query("SELECT DISTINCT p.brand FROM Product p WHERE p.brand IS NOT NULL ORDER BY p.brand")
    List<String> findDistinctBrands();

    long countByCategoryId(Long categoryId);
    long countByStockLessThanEqual(Integer threshold);
}
