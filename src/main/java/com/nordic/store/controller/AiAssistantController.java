package com.nordic.store.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nordic.store.model.Product;
import com.nordic.store.model.PromoCode;
import com.nordic.store.repository.ProductRepository;
import com.nordic.store.repository.PromoCodeRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/ai")
public class AiAssistantController {

    private final ProductRepository productRepository;
    private final PromoCodeRepository promoCodeRepository;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    @Value("${gemini.api.key:}")
    private String apiKey;

    @Value("${gemini.model:gemini-3.5-flash-lite}")
    private String model;

    public AiAssistantController(ProductRepository productRepository,
                                 PromoCodeRepository promoCodeRepository,
                                 ObjectMapper objectMapper) {
        this.productRepository = productRepository;
        this.promoCodeRepository = promoCodeRepository;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .build();
    }

    @PostMapping("/chat")
    public ResponseEntity<?> chat(@RequestBody Map<String, Object> body) {
        String userMessage = String.valueOf(body.getOrDefault("message", "")).trim();
        if (userMessage.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("reply", "Напишите ваш вопрос, и я помогу выбрать технику."));
        }

        if (apiKey == null || apiKey.isBlank() || apiKey.startsWith("ВСТАВЬТЕ_")) {
            return ResponseEntity.ok(Map.of(
                    "reply", "Ключ Gemini не указан. Добавьте его в application.properties и перезапустите сервер."
            ));
        }

        try {
            String systemPrompt = """
                Ты — вежливый ИИ-консультант интернет-магазина электроники NORDIC TECH.
                Отвечай на русском языке кратко, дружелюбно и по делу.
                Помогай выбирать товары, сравнивать характеристики и подсказывай промокоды.
                Опирайся ТОЛЬКО на актуальный каталог магазина ниже:

                """ + buildStoreContext();

            Map<String, Object> payload = Map.of(
                    "systemInstruction", Map.of("parts", List.of(Map.of("text", systemPrompt))),
                    "contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", userMessage)))),
                    "generationConfig", Map.of("temperature", 0.5, "maxOutputTokens", 700)
            );

            String cleanModel = model.replaceAll("[\"\\s]", "").replaceFirst("^models/", "");
            if (cleanModel.isEmpty()) cleanModel = "gemini-3.6-flash";
            String url = "https://generativelanguage.googleapis.com/v1beta/models/" + cleanModel + ":generateContent?key=" + apiKey.replaceAll("[\"\\s]", "");
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofSeconds(30))
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload)))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            JsonNode root = objectMapper.readTree(response.body());

            if (response.statusCode() != 200) {
                String errMsg = root.path("error").path("message").asText("Ошибка Gemini API");
                return ResponseEntity.ok(Map.of("reply", "Ошибка Gemini: " + errMsg));
            }

            String reply = root.path("candidates").path(0).path("content").path("parts").path(0).path("text")
                    .asText("Не удалось сформировать ответ.");

            return ResponseEntity.ok(Map.of("reply", reply));
        } catch (Exception e) {
            return ResponseEntity.ok(Map.of("reply", "Ошибка соединения с Gemini: " + e.getMessage()));
        }
    }

    private String buildStoreContext() {
        List<Product> products = productRepository.findAll();
        String prodList = products.stream()
                .map(p -> String.format("- %s (%s, %s) — %s ₽, в наличии: %d шт. (%s)",
                        p.getTitle(), p.getBrand(), p.getCategory().getName(),
                        p.getPrice().toPlainString(), p.getStock(),
                        p.getSpecs() != null ? p.getSpecs() : p.getDescription()))
                .collect(Collectors.joining("\n"));

        List<PromoCode> promos = promoCodeRepository.findAll().stream().filter(PromoCode::isActive).toList();
        String promoList = promos.stream()
                .map(pr -> String.format("- %s: скидка %d%% от %s ₽",
                        pr.getCode(), pr.getDiscountPercent(), pr.getMinOrderAmount().toPlainString()))
                .collect(Collectors.joining("\n"));

        return prodList + "\n\nПРОМОКОДЫ:\n" + promoList;
    }
}
