package com.nordic.store.controller;

import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

@RestController
@RequestMapping("/api/analytics")
@SuppressWarnings({"unchecked", "rawtypes"})
public class AnalyticsController {

    private static final DateTimeFormatter ISO_DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter SHORT_DAY = DateTimeFormatter.ofPattern("dd.MM");

    @PersistenceContext
    private EntityManager entityManager;

    private final TransactionTemplate txTemplate;
    private volatile boolean historyTableReady = false;

    public AnalyticsController(PlatformTransactionManager txManager) {
        this.txTemplate = new TransactionTemplate(txManager);
    }

    @GetMapping("/price-history/{productId}")
    public ResponseEntity getPriceHistory(@PathVariable("productId") final Long productId) {
        try {
            Object result = txTemplate.execute(new TransactionCallback() {
                public Object doInTransaction(TransactionStatus status) {
                    ensureHistoryTable();
                    double currentPrice = findProductPrice(productId);
                    List rows = entityManager.createNativeQuery(
                            "SELECT price, recorded_at FROM product_price_history " +
                            "WHERE product_id = :pid ORDER BY recorded_at ASC, id ASC"
                    ).setParameter("pid", productId).getResultList();

                    if (rows.isEmpty() && currentPrice > 0) {
                        seedInitialHistory(productId, currentPrice);
                        rows = entityManager.createNativeQuery(
                                "SELECT price, recorded_at FROM product_price_history " +
                                "WHERE product_id = :pid ORDER BY recorded_at ASC, id ASC"
                        ).setParameter("pid", productId).getResultList();
                    } else if (!rows.isEmpty() && currentPrice > 0) {
                        Object[] lastRow = (Object[]) rows.get(rows.size() - 1);
                        double lastPrice = toDouble(lastRow[0]);
                        if (Math.abs(lastPrice - currentPrice) >= 1.0) {
                            entityManager.createNativeQuery(
                                    "INSERT INTO product_price_history (product_id, price, recorded_at) " +
                                    "VALUES (:pid, :price, CURRENT_TIMESTAMP)"
                            )
                            .setParameter("pid", productId)
                            .setParameter("price", BigDecimal.valueOf(Math.round(currentPrice)))
                            .executeUpdate();

                            rows = entityManager.createNativeQuery(
                                    "SELECT price, recorded_at FROM product_price_history " +
                                    "WHERE product_id = :pid ORDER BY recorded_at ASC, id ASC"
                            ).setParameter("pid", productId).getResultList();
                        }
                    }

                    List points = new ArrayList();
                    double minPrice = Double.MAX_VALUE;
                    double maxPrice = 0.0;
                    for (Object obj : rows) {
                        Object[] r = (Object[]) obj;
                        double p = Math.round(toDouble(r[0]));
                        LocalDate d = toLocalDate(r[1]);
                        if (p < minPrice) minPrice = p;
                        if (p > maxPrice) maxPrice = p;
                        Map pt = new LinkedHashMap();
                        pt.put("date", d.format(ISO_DAY));
                        pt.put("label", d.format(SHORT_DAY));
                        pt.put("price", p);
                        points.add(pt);
                    }

                    if (minPrice == Double.MAX_VALUE) minPrice = currentPrice;
                    if (maxPrice == 0.0) maxPrice = currentPrice;

                    Map res = new LinkedHashMap();
                    res.put("productId", productId);
                    res.put("currentPrice", Math.round(currentPrice));
                    res.put("minPrice", Math.round(minPrice));
                    res.put("maxPrice", Math.round(maxPrice));
                    res.put("points", points);
                    return res;
                }
            });
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", rootMsg(e)));
        }
    }

    @GetMapping("/dashboard")
    public ResponseEntity getDashboardAnalytics(@RequestParam(value = "days", defaultValue = "14") final int daysParam) {
        if (!isAdmin()) {
            return ResponseEntity.status(403).body(Map.of("error", "Аналитика доступна только администратору"));
        }
        final int days = Math.max(7, Math.min(60, daysParam));
        try {
            List orders = safeQuery("SELECT o FROM Order o");
            List products = safeQuery("SELECT p FROM Product p");

            Map<Long, String> prodCategoryById = new HashMap<>();
            Map<String, String> prodCategoryByName = new HashMap<>();
            Map<String, Integer> catalogCountByCat = new LinkedHashMap<>();

            for (Object p : products) {
                Long pid = toLongObj(invokeRaw(p, "getId"));
                String pname = firstStr(p, "getName", "getTitle").toLowerCase();
                String cat = extractCategoryName(invokeRaw(p, "getCategory"));
                if (pid != null) prodCategoryById.put(pid, cat);
                if (!pname.isEmpty()) prodCategoryByName.put(pname, cat);
                catalogCountByCat.put(cat, catalogCountByCat.getOrDefault(cat, 0) + 1);
            }

            LocalDate today = LocalDate.now();
            Map<String, Double> dailyRevMap = new LinkedHashMap<>();
            Map<String, Integer> dailyOrdMap = new LinkedHashMap<>();
            for (int i = days - 1; i >= 0; i--) {
                String key = today.minusDays(i).format(ISO_DAY);
                dailyRevMap.put(key, 0.0);
                dailyOrdMap.put(key, 0);
            }

            double totalRevenue = 0.0;
            Map<String, Integer> statusCounts = new LinkedHashMap<>();
            Map<String, Double> categoryRev = new LinkedHashMap<>();
            Map<String, Integer> categoryQty = new LinkedHashMap<>();

            for (Object o : orders) {
                double amount = firstDouble(o, "getTotalAmount", "getTotalPrice", "getTotal", "getAmount", "getFinalPrice");
                totalRevenue += amount;

                LocalDate od = extractOrderDate(o);
                String dayKey = od.format(ISO_DAY);
                if (dailyRevMap.containsKey(dayKey)) {
                    dailyRevMap.put(dayKey, dailyRevMap.get(dayKey) + amount);
                    dailyOrdMap.put(dayKey, dailyOrdMap.get(dayKey) + 1);
                }

                String st = firstStr(o, "getStatus", "getOrderStatus");
                if (st.isEmpty()) st = "NEW";
                statusCounts.put(st, statusCounts.getOrDefault(st, 0) + 1);

                Collection items = extractOrderItems(o);
                if (items != null) {
                    for (Object it : items) {
                        int qty = Math.max(1, (int) Math.round(firstDouble(it, "getQuantity", "getCount")));
                        double itemPrice = firstDouble(it, "getPrice", "getUnitPrice", "getSubtotal");
                        Object prodObj = invokeRaw(it, "getProduct");
                        String cat = null;
                        if (prodObj != null) {
                            cat = extractCategoryName(invokeRaw(prodObj, "getCategory"));
                        }
                        if (cat == null || cat.isEmpty() || "Электроника".equals(cat)) {
                            Long pid = toLongObj(firstObj(it, "getProductId"));
                            if (pid != null && prodCategoryById.containsKey(pid)) {
                                cat = prodCategoryById.get(pid);
                            } else {
                                String iname = firstStr(it, "getProductName", "getName", "getTitle").toLowerCase();
                                if (!iname.isEmpty() && prodCategoryByName.containsKey(iname)) {
                                    cat = prodCategoryByName.get(iname);
                                }
                            }
                        }
                        if (cat == null || cat.isEmpty()) cat = "Электроника";
                        categoryQty.put(cat, categoryQty.getOrDefault(cat, 0) + qty);
                        categoryRev.put(cat, categoryRev.getOrDefault(cat, 0.0) + (itemPrice * qty));
                    }
                }
            }

            List dailyList = new ArrayList();
            for (Map.Entry<String, Double> e : dailyRevMap.entrySet()) {
                LocalDate d = LocalDate.parse(e.getKey(), ISO_DAY);
                Map row = new LinkedHashMap();
                row.put("date", e.getKey());
                row.put("label", d.format(SHORT_DAY));
                row.put("revenue", Math.round(e.getValue()));
                row.put("orders", dailyOrdMap.getOrDefault(e.getKey(), 0));
                dailyList.add(row);
            }

            List catList = new ArrayList();
            boolean hasSalesByCat = !categoryQty.isEmpty();
            Map<String, Integer> sourceCat = hasSalesByCat ? categoryQty : catalogCountByCat;
            for (Map.Entry<String, Integer> e : sourceCat.entrySet()) {
                Map row = new LinkedHashMap();
                row.put("category", e.getKey());
                row.put("count", e.getValue());
                row.put("revenue", Math.round(categoryRev.getOrDefault(e.getKey(), 0.0)));
                catList.add(row);
            }
            Collections.sort(catList, new Comparator() {
                public int compare(Object a, Object b) {
                    Map ma = (Map) a;
                    Map mb = (Map) b;
                    long ra = toLong(mb.get("revenue"));
                    long rb = toLong(ma.get("revenue"));
                    if (ra != rb) return Long.compare(ra, rb);
                    return Long.compare(toLong(mb.get("count")), toLong(ma.get("count")));
                }
            });

            List statusList = new ArrayList();
            for (Map.Entry<String, Integer> e : statusCounts.entrySet()) {
                Map row = new LinkedHashMap();
                row.put("status", e.getKey());
                row.put("count", e.getValue());
                statusList.add(row);
            }

            int totalOrders = orders.size();
            long avgCheck = totalOrders > 0 ? Math.round(totalRevenue / totalOrders) : 0L;

            Map summary = new LinkedHashMap();
            summary.put("totalRevenue", Math.round(totalRevenue));
            summary.put("totalOrders", totalOrders);
            summary.put("avgOrderValue", avgCheck);
            summary.put("totalProducts", products.size());
            summary.put("categoryMetric", hasSalesByCat ? "sales" : "catalog");

            Map res = new LinkedHashMap();
            res.put("summary", summary);
            res.put("dailyRevenue", dailyList);
            res.put("categories", catList);
            res.put("statuses", statusList);
            return ResponseEntity.ok(res);
        } catch (Exception e) {
            return ResponseEntity.internalServerError().body(Map.of("error", rootMsg(e)));
        }
    }

    private void ensureHistoryTable() {
        if (historyTableReady) return;
        entityManager.createNativeQuery(
                "CREATE TABLE IF NOT EXISTS product_price_history (" +
                "id BIGSERIAL PRIMARY KEY, " +
                "product_id BIGINT NOT NULL, " +
                "price NUMERIC(14,2) NOT NULL, " +
                "recorded_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP)"
        ).executeUpdate();
        historyTableReady = true;
    }

    private void seedInitialHistory(Long productId, double currentPrice) {
        Random rnd = new Random(productId * 31337L + 17L);
        int[] offsets = new int[]{35, 26, 18, 11, 5, 0};
        double[] factors = new double[]{
                1.05 + rnd.nextDouble() * 0.06,
                1.03 + rnd.nextDouble() * 0.05,
                1.01 + rnd.nextDouble() * 0.05,
                0.98 + rnd.nextDouble() * 0.05,
                1.00 + rnd.nextDouble() * 0.03,
                1.0
        };
        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < offsets.length; i++) {
            double raw = (i == offsets.length - 1) ? currentPrice : (currentPrice * factors[i]);
            long rounded = Math.max(100L, Math.round(raw / 100.0) * 100L);
            if (i == offsets.length - 1) rounded = Math.round(currentPrice);
            Timestamp ts = Timestamp.valueOf(now.minusDays(offsets[i]));
            entityManager.createNativeQuery(
                    "INSERT INTO product_price_history (product_id, price, recorded_at) " +
                    "VALUES (:pid, :price, :ts)"
            )
            .setParameter("pid", productId)
            .setParameter("price", BigDecimal.valueOf(rounded))
            .setParameter("ts", ts)
            .executeUpdate();
        }
    }

    private double findProductPrice(Long id) {
        for (Object key : new Object[]{id, id.intValue()}) {
            try {
                List list = entityManager.createQuery("SELECT p FROM Product p WHERE p.id = :id")
                        .setParameter("id", key)
                        .getResultList();
                if (!list.isEmpty()) {
                    return firstDouble(list.get(0), "getPrice");
                }
            } catch (Exception ignored) {
            }
        }
        return 0.0;
    }

    private List safeQuery(String jpql) {
        try {
            return entityManager.createQuery(jpql).getResultList();
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    private Collection extractOrderItems(Object order) {
        for (String m : new String[]{"getItems", "getOrderItems"}) {
            Object v = invokeRaw(order, m);
            if (v instanceof Collection) return (Collection) v;
        }
        return null;
    }

    private LocalDate extractOrderDate(Object order) {
        for (String m : new String[]{"getCreatedAt", "getOrderDate", "getDate", "getUpdatedAt"}) {
            Object v = invokeRaw(order, m);
            if (v != null) return toLocalDate(v);
        }
        return LocalDate.now();
    }

    private LocalDate toLocalDate(Object v) {
        if (v instanceof LocalDate) return (LocalDate) v;
        if (v instanceof LocalDateTime) return ((LocalDateTime) v).toLocalDate();
        if (v instanceof Timestamp) return ((Timestamp) v).toLocalDateTime().toLocalDate();
        if (v instanceof Date) return ((Date) v).toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
        if (v instanceof Instant) return ((Instant) v).atZone(ZoneId.systemDefault()).toLocalDate();
        try {
            String s = String.valueOf(v);
            if (s.length() >= 10) return LocalDate.parse(s.substring(0, 10), ISO_DAY);
        } catch (Exception ignored) {
        }
        return LocalDate.now();
    }

    private String extractCategoryName(Object catObj) {
        if (catObj == null) return "Электроника";
        if (catObj.getClass().isAnnotationPresent(Entity.class)) {
            String n = firstStr(catObj, "getName", "getTitle");
            return n.isEmpty() ? "Электроника" : n;
        }
        String s = String.valueOf(catObj).trim();
        return s.isEmpty() || "null".equalsIgnoreCase(s) ? "Электроника" : s;
    }

    private boolean isAdmin() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) return false;
        Object principal = auth.getPrincipal();
        if (principal == null || "anonymousUser".equals(String.valueOf(principal))) return false;

        if (auth.getAuthorities() != null) {
            for (Object gaObj : auth.getAuthorities()) {
                GrantedAuthority ga = (GrantedAuthority) gaObj;
                if (ga != null && ga.getAuthority() != null && ga.getAuthority().toUpperCase().contains("ADMIN")) {
                    return true;
                }
            }
        }

        String email = auth.getName();
        if (email != null && !email.trim().isEmpty()) {
            try {
                List rows = entityManager.createNativeQuery("SELECT role FROM users WHERE LOWER(email) = LOWER(:email)")
                        .setParameter("email", email.trim())
                        .getResultList();
                if (!rows.isEmpty() && rows.get(0) != null && String.valueOf(rows.get(0)).toUpperCase().contains("ADMIN")) {
                    return true;
                }
            } catch (Exception ignored) {
            }
        }
        return false;
    }

    private Object invokeRaw(Object target, String method) {
        if (target == null) return null;
        try {
            Method m = target.getClass().getMethod(method);
            return m.invoke(target);
        } catch (Exception e) {
            return null;
        }
    }

    private Object firstObj(Object target, String... methods) {
        for (String m : methods) {
            Object v = invokeRaw(target, m);
            if (v != null) return v;
        }
        return null;
    }

    private String firstStr(Object target, String... methods) {
        for (String m : methods) {
            Object v = invokeRaw(target, m);
            if (v != null && !"null".equalsIgnoreCase(String.valueOf(v))) return String.valueOf(v).trim();
        }
        return "";
    }

    private double firstDouble(Object target, String... methods) {
        for (String m : methods) {
            Object v = invokeRaw(target, m);
            if (v != null) return toDouble(v);
        }
        return 0.0;
    }

    private double toDouble(Object v) {
        if (v instanceof Number) return ((Number) v).doubleValue();
        try {
            return Double.parseDouble(String.valueOf(v).replaceAll("[^0-9.-]", ""));
        } catch (Exception e) {
            return 0.0;
        }
    }

    private long toLong(Object v) {
        return Math.round(toDouble(v));
    }

    private Long toLongObj(Object v) {
        if (v == null) return null;
        if (v instanceof Number) return ((Number) v).longValue();
        try {
            return Long.parseLong(String.valueOf(v));
        } catch (Exception e) {
            return null;
        }
    }

    private String rootMsg(Throwable e) {
        Throwable r = e;
        while (r.getCause() != null) r = r.getCause();
        return r.getMessage() != null ? r.getMessage() : r.getClass().getSimpleName();
    }
}
