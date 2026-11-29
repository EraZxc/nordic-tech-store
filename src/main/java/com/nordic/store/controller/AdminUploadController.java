package com.nordic.store.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/upload")
public class AdminUploadController {

    @PostMapping("/image")
    public ResponseEntity<?> uploadProductImage(@RequestParam("file") MultipartFile file) {
        try {
            if (file.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("message", "Файл изображения не выбран"));
            }
            String orig = file.getOriginalFilename() != null ? file.getOriginalFilename() : "product.jpg";
            String ext = orig.contains(".") ? orig.substring(orig.lastIndexOf(".")) : ".jpg";
            String filename = "prod_" + UUID.randomUUID().toString().substring(0, 8) + ext;

            Path srcDir = Path.of("src/main/resources/static/uploads");
            Path targetDir = Path.of("target/classes/static/uploads");
            Files.createDirectories(srcDir);
            Files.createDirectories(targetDir);

            Path savedSrc = srcDir.resolve(filename);
            Files.copy(file.getInputStream(), savedSrc, StandardCopyOption.REPLACE_EXISTING);
            Files.copy(savedSrc, targetDir.resolve(filename), StandardCopyOption.REPLACE_EXISTING);

            return ResponseEntity.ok(Map.of("url", "/uploads/" + filename));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", "Ошибка загрузки фото: " + e.getMessage()));
        }
    }
}
