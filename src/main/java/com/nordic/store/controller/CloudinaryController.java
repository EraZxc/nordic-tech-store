package com.nordic.store.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;

@RestController
public class CloudinaryController {

    @Value("${cloudinary.cloud-name:}")
    private String cloudName;

    @Value("${cloudinary.api-key:}")
    private String apiKey;

    @Value("${cloudinary.api-secret:}")
    private String apiSecret;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    @GetMapping("/api/media/status")
    public ResponseEntity getMediaStatus() {
        boolean configured = isConfigured();
        Map res = new LinkedHashMap();
        res.put("configured", configured);
        res.put("cloudName", configured ? cloudName : "");
        res.put("mode", configured ? "cloudinary" : "local");
        return ResponseEntity.ok(res);
    }

    @PostMapping("/api/media/config")
    public ResponseEntity saveMediaConfig(@RequestBody Map body) {
        String cName = trimVal(body.get("cloudName"));
        String aKey = trimVal(body.get("apiKey"));
        String aSecret = trimVal(body.get("apiSecret"));

        if (cName.isEmpty() || aKey.isEmpty() || aSecret.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Заполните Cloud Name, API Key и API Secret"
            ));
        }

        this.cloudName = cName;
        this.apiKey = aKey;
        this.apiSecret = aSecret;
        persistProperties(cName, aKey, aSecret);

        return ResponseEntity.ok(Map.of(
                "success", true,
                "configured", true,
                "cloudName", cName
        ));
    }

    @PostMapping("/api/media/upload")
    public ResponseEntity uploadImage(@RequestParam("file") MultipartFile file) {
        try {
            if (file == null || file.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "Файл не выбран"));
            }
            String contentType = file.getContentType() != null ? file.getContentType() : "image/jpeg";
            if (!contentType.startsWith("image/")) {
                return ResponseEntity.badRequest().body(Map.of("error", "Разрешены только изображения (JPG, PNG, WEBP)"));
            }

            if (isConfigured()) {
                return uploadToCloudinary(file, contentType);
            }
            return uploadLocally(file);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of(
                    "error", "Ошибка загрузки: " + e.getMessage()
            ));
        }
    }

    @GetMapping("/uploads/{filename:.+}")
    public ResponseEntity serveLocalUpload(@PathVariable String filename) {
        try {
            Path file = Paths.get("uploads").resolve(filename).normalize();
            Resource resource = new UrlResource(file.toUri());
            if (!resource.exists() || !resource.isReadable()) {
                return ResponseEntity.notFound().build();
            }
            String mime = Files.probeContentType(file);
            if (mime == null) mime = "image/jpeg";
            return ResponseEntity.ok()
                    .header(HttpHeaders.CACHE_CONTROL, "public, max-age=86400")
                    .contentType(MediaType.parseMediaType(mime))
                    .body(resource);
        } catch (Exception e) {
            return ResponseEntity.notFound().build();
        }
    }

    private ResponseEntity uploadToCloudinary(MultipartFile file, String contentType) throws Exception {
        long timestamp = System.currentTimeMillis() / 1000L;
        String folder = "nordic-tech-store";
        String toSign = "folder=" + folder + "&timestamp=" + timestamp + apiSecret;
        String signature = sha1Hex(toSign);

        String boundary = "----NordicCloud" + UUID.randomUUID().toString().replace("-", "");
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        writeFormField(out, boundary, "api_key", apiKey);
        writeFormField(out, boundary, "timestamp", String.valueOf(timestamp));
        writeFormField(out, boundary, "folder", folder);
        writeFormField(out, boundary, "signature", signature);

        String origName = file.getOriginalFilename() != null ? file.getOriginalFilename() : "product.jpg";
        out.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(("Content-Disposition: form-data; name=\"file\"; filename=\"" + origName.replace("\"", "") + "\"\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(("Content-Type: " + contentType + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(file.getBytes());
        out.write("\r\n".getBytes(StandardCharsets.UTF_8));
        out.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));

        String endpoint = "https://api.cloudinary.com/v1_1/" + cloudName + "/image/upload";
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(endpoint))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray()))
                .build();

        HttpResponse resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        String respBody = String.valueOf(resp.body());
        JsonNode json = objectMapper.readTree(respBody);

        if (resp.statusCode() > 399 || json.has("error")) {
            String msg = json.path("error").path("message").asText("Ошибка ответа Cloudinary");
            return ResponseEntity.badRequest().body(Map.of("error", "Cloudinary: " + msg));
        }

        String secureUrl = json.path("secure_url").asText();
        String optimizedUrl = secureUrl.contains("/upload/")
                ? secureUrl.replaceFirst("/upload/", "/upload/f_auto,q_auto/")
                : secureUrl;

        Map result = new LinkedHashMap();
        result.put("url", optimizedUrl);
        result.put("rawUrl", secureUrl);
        result.put("publicId", json.path("public_id").asText());
        result.put("provider", "cloudinary");
        result.put("bytes", json.path("bytes").asLong(file.getSize()));
        return ResponseEntity.ok(result);
    }

    private ResponseEntity uploadLocally(MultipartFile file) throws Exception {
        Path uploadDir = Paths.get("uploads");
        Files.createDirectories(uploadDir);
        String orig = file.getOriginalFilename() != null ? file.getOriginalFilename() : "img.jpg";
        String ext = orig.contains(".") ? orig.substring(orig.lastIndexOf('.')).toLowerCase() : ".jpg";
        if (!ext.matches("\\.(jpg|jpeg|png|webp|gif|avif)")) ext = ".jpg";

        String filename = UUID.randomUUID().toString().substring(0, 12) + ext;
        Files.write(uploadDir.resolve(filename), file.getBytes());

        Map result = new LinkedHashMap();
        result.put("url", "/uploads/" + filename);
        result.put("provider", "local");
        result.put("bytes", file.getSize());
        return ResponseEntity.ok(result);
    }

    private void writeFormField(ByteArrayOutputStream out, String boundary, String name, String value) throws Exception {
        String part = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n"
                + value + "\r\n";
        out.write(part.getBytes(StandardCharsets.UTF_8));
    }

    private String sha1Hex(String input) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-1");
        byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private boolean isConfigured() {
        return !trimVal(cloudName).isEmpty() && !trimVal(apiKey).isEmpty() && !trimVal(apiSecret).isEmpty();
    }

    private String trimVal(Object s) {
        return s == null ? "" : String.valueOf(s).trim();
    }

    private void persistProperties(String cName, String aKey, String aSecret) {
        try {
            Path propPath = Paths.get("src/main/resources/application.properties");
            if (!Files.exists(propPath)) return;
            List lines = Files.readAllLines(propPath, StandardCharsets.UTF_8);
            List filtered = new ArrayList();
            for (Object obj : lines) {
                String l = String.valueOf(obj);
                if (!l.startsWith("cloudinary.")) filtered.add(l);
            }
            filtered.add("cloudinary.cloud-name=" + cName);
            filtered.add("cloudinary.api-key=" + aKey);
            filtered.add("cloudinary.api-secret=" + aSecret);
            Files.write(propPath, filtered, StandardCharsets.UTF_8);
        } catch (Exception ignored) {
        }
    }
}
