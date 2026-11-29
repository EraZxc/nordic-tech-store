package com.nordic.store.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/maps")
public class MapConfigController {

    @Value("${twogis.api.key:}")
    private String apiKey;

    @GetMapping("/config")
    public Map<String, Object> getMapConfig() {
        String cleanKey = apiKey == null ? "" : apiKey.trim();
        boolean configured = !cleanKey.isEmpty() && !cleanKey.startsWith("ВСТАВЬТЕ_");

        List<Map<String, Object>> stores = List.of(
                Map.of(
                        "id", 1,
                        "name", "NORDIC TECH Flagship — Esentai",
                        "address", "г. Алматы, пр. Аль-Фараби, 77/7",
                        "hours", "Ежедневно: 10:00 – 22:00",
                        "phone", "+7 (700) 100-20-30",
                        "badge", "Флагман • Шоурум и сервис",
                        "lon", 76.928635,
                        "lat", 43.218345
                ),
                Map.of(
                        "id", 2,
                        "name", "NORDIC TECH — Достык Плаза",
                        "address", "г. Алматы, мкр. Самал-2, 111 (ТРЦ Dostyk Plaza)",
                        "hours", "Ежедневно: 10:00 – 22:00",
                        "phone", "+7 (700) 100-20-31",
                        "badge", "Пункт выдачи за 15 минут",
                        "lon", 76.956320,
                        "lat", 43.233610
                ),
                Map.of(
                        "id", 3,
                        "name", "NORDIC TECH — Центр / Абая",
                        "address", "г. Алматы, пр. Абая, 109в",
                        "hours", "Пн–Сб: 09:30 – 20:30",
                        "phone", "+7 (700) 100-20-32",
                        "badge", "Склад и экспресс-выдача",
                        "lon", 76.904180,
                        "lat", 43.240450
                )
        );

        return Map.of(
                "apiKey", configured ? cleanKey : "",
                "configured", configured,
                "city", "Алматы",
                "center", List.of(76.9320, 43.2310),
                "stores", stores
        );
    }
}
