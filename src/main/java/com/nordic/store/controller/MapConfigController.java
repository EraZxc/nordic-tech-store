package com.nordic.store.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/config")
public class MapConfigController {

    private volatile String apiKey;

    public MapConfigController(@Value("${twogis.api.key:}") String apiKey) {
        this.apiKey = apiKey != null ? apiKey.trim() : "";
    }

    @GetMapping("/2gis")
    public ResponseEntity<?> get2GisKey() {
        return ResponseEntity.ok(Map.of("apiKey", apiKey != null ? apiKey : ""));
    }

    @PostMapping("/2gis")
    public ResponseEntity<?> update2GisKey(@RequestBody Map<String, String> body) {
        String key = body.get("apiKey");
        if (key != null) {
            this.apiKey = key.trim();
        }
        return ResponseEntity.ok(Map.of("saved", true, "apiKey", this.apiKey));
    }
}
