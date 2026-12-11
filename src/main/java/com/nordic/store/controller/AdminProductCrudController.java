package com.nordic.store.controller;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Id;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.metamodel.EntityType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

@RestController
@RequestMapping("/api/admin/products")
@SuppressWarnings({"unchecked", "rawtypes"})
public class AdminProductCrudController {

    @PersistenceContext
    private EntityManager entityManager;

    private final TransactionTemplate txTemplate;

    public AdminProductCrudController(PlatformTransactionManager txManager) {
        this.txTemplate = new TransactionTemplate(txManager);
    }

    @GetMapping
    public ResponseEntity listProducts() {
        try {
            List raw = entityManager.createQuery("SELECT p FROM Product p").getResultList();
            List items = new ArrayList();
            for (Object p : raw) {
                items.add(toMap(p));
            }
            Collections.sort(items, new Comparator() {
                public int compare(Object a, Object b) {
                    return Long.compare(toLong(((Map) b).get("id")), toLong(((Map) a).get("id")));
                }
            });
            return ResponseEntity.ok(items);
        } catch (Exception e) {
            return errResp(500, e);
        }
    }

    @PostMapping
    public ResponseEntity createProduct(@RequestBody final Map body) {
        try {
            Object saved = txTemplate.execute(new TransactionCallback() {
                public Object doInTransaction(TransactionStatus status) {
                    try {
                        syncPostgresSequence();
                        Class prodClass = resolveProductClass();
                        if (prodClass == null) {
                            throw new IllegalStateException("Сущность Product не найдена");
                        }
                        Object prod = prodClass.getDeclaredConstructor().newInstance();
                        applyFields(prod, body, true);
                        fillRequiredDefaults(prod);
                        entityManager.persist(prod);
                        entityManager.flush();
                        return toMap(prod);
                    } catch (Exception ex) {
                        status.setRollbackOnly();
                        throw new RuntimeException(ex);
                    }
                }
            });
            return ResponseEntity.ok(saved);
        } catch (Exception e) {
            return errResp(400, e);
        }
    }

    @PutMapping("/{id}")
    public ResponseEntity updateProduct(@PathVariable("id") final Long id, @RequestBody final Map body) {
        try {
            Object updated = txTemplate.execute(new TransactionCallback() {
                public Object doInTransaction(TransactionStatus status) {
                    try {
                        Object prod = findProductById(id);
                        if (prod == null) {
                            return null;
                        }
                        applyFields(prod, body, false);
                        fillRequiredDefaults(prod);
                        Object merged = entityManager.merge(prod);
                        entityManager.flush();
                        return toMap(merged);
                    } catch (Exception ex) {
                        status.setRollbackOnly();
                        throw new RuntimeException(ex);
                    }
                }
            });
            if (updated == null) {
                return ResponseEntity.notFound().build();
            }
            return ResponseEntity.ok(updated);
        } catch (Exception e) {
            return errResp(400, e);
        }
    }

    @DeleteMapping("/{id}")
    public ResponseEntity deleteProduct(@PathVariable("id") final Long id) {
        try {
            Object res = txTemplate.execute(new TransactionCallback() {
                public Object doInTransaction(TransactionStatus status) {
                    Object prod = findProductById(id);
                    if (prod == null) return null;
                    try {
                        entityManager.remove(prod);
                        entityManager.flush();
                        return Map.of("deleted", true);
                    } catch (Exception fkEx) {
                        setSmartProp(prod, 0, "setStock", "setStockQuantity", "setQuantity");
                        setSmartProp(prod, false, "setActive", "setAvailable", "setInStock");
                        entityManager.merge(prod);
                        entityManager.flush();
                        return Map.of("deleted", false, "message", "Товар участвовал в заказах — остаток обнулён");
                    }
                }
            });
            if (res == null) return ResponseEntity.notFound().build();
            return ResponseEntity.ok(res);
        } catch (Exception e) {
            return errResp(400, e);
        }
    }

    private void syncPostgresSequence() {
        for (String tbl : new String[]{"products", "product"}) {
            try {
                entityManager.createNativeQuery(
                        "SELECT setval(pg_get_serial_sequence('" + tbl + "', 'id'), COALESCE((SELECT MAX(id) FROM " + tbl + "), 0) + 1, false)"
                ).getSingleResult();
                return;
            } catch (Exception ignored) {
            }
        }
    }

    private ResponseEntity errResp(int status, Throwable e) {
        Throwable root = e;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        String msg = root.getMessage() != null ? root.getMessage() : root.getClass().getSimpleName();
        Map m = new LinkedHashMap();
        m.put("error", msg);
        return ResponseEntity.status(status).body(m);
    }

    private Object findProductById(Long id) {
        for (Object key : new Object[]{id, id.intValue()}) {
            try {
                List list = entityManager.createQuery("SELECT p FROM Product p WHERE p.id = :id")
                        .setParameter("id", key)
                        .getResultList();
                if (!list.isEmpty()) return list.get(0);
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private Class resolveProductClass() {
        for (Object obj : entityManager.getMetamodel().getEntities()) {
            EntityType et = (EntityType) obj;
            if ("Product".equals(et.getName())) return et.getJavaType();
        }
        return null;
    }

    private void applyFields(Object prod, Map body, boolean isNew) {
        if (body.get("name") != null) setSmartProp(prod, body.get("name"), "setName", "setTitle");
        if (body.get("category") != null) setSmartProp(prod, body.get("category"), "setCategory");
        if (body.get("brand") != null) setSmartProp(prod, body.get("brand"), "setBrand", "setManufacturer");
        if (body.get("price") != null) setSmartProp(prod, body.get("price"), "setPrice");
        if (body.get("stock") != null) {
            setSmartProp(prod, body.get("stock"), "setStock", "setStockQuantity", "setQuantity");
            boolean available = toLong(body.get("stock")) != 0;
            setSmartProp(prod, available, "setInStock", "setAvailable");
        }
        if (body.get("imageUrl") != null) {
            setSmartProp(prod, body.get("imageUrl"), "setImageUrl", "setImage", "setPhotoUrl", "setPictureUrl", "setImgUrl");
        }
        if (body.get("description") != null) {
            setSmartProp(prod, body.get("description"), "setDescription", "setDetails");
        }
        if (isNew) {
            setSmartProp(prod, true, "setActive", "setAvailable", "setInStock");
            setSmartProp(prod, LocalDateTime.now(), "setCreatedAt");
            setSmartProp(prod, 5.0, "setRating");
            setSmartProp(prod, 0, "setReviewsCount", "setReviewCount");
        }
    }

    private void fillRequiredDefaults(Object prod) {
        String uid = String.valueOf(System.currentTimeMillis() % 1000000);
        for (Class c = prod.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.isAnnotationPresent(Id.class)) continue;
                try {
                    f.setAccessible(true);
                    if (f.get(prod) != null) continue;
                    String fn = f.getName().toLowerCase();
                    Class ft = f.getType();
                    Column col = f.getAnnotation(Column.class);
                    boolean mustFill = (col != null && (!col.nullable() || col.unique()))
                            || fn.matches("sku|slug|code|article|category|brand|imageurl|image|description|instock|active|available");
                    if (!mustFill) continue;

                    if (ft == String.class) {
                        if (fn.contains("sku") || fn.contains("slug") || fn.contains("code") || fn.contains("article")) {
                            f.set(prod, "NORDIC-" + uid);
                        } else if (fn.contains("cat")) {
                            f.set(prod, "Электроника");
                        } else if (fn.contains("brand")) {
                            f.set(prod, "Nordic");
                        } else if (fn.contains("img") || fn.contains("image") || fn.contains("photo")) {
                            f.set(prod, "https://placehold.co/600x600?text=Nordic+Tech");
                        } else {
                            f.set(prod, "");
                        }
                    } else if (ft.isAnnotationPresent(Entity.class)) {
                        f.set(prod, resolveOrCreateEntity(ft, "Электроника"));
                    } else if (ft.isEnum() && ft.getEnumConstants().length != 0) {
                        f.set(prod, ft.getEnumConstants()[0]);
                    } else if (ft == BigDecimal.class) {
                        f.set(prod, BigDecimal.ZERO);
                    } else if (ft == Double.class) {
                        f.set(prod, 0.0);
                    } else if (ft == Integer.class) {
                        f.set(prod, fn.contains("stock") || fn.contains("quant") ? 10 : 0);
                    } else if (ft == Boolean.class) {
                        f.set(prod, Boolean.TRUE);
                    } else if (ft == LocalDateTime.class) {
                        f.set(prod, LocalDateTime.now());
                    }
                } catch (Exception ignored) {
                }
            }
        }
    }

    private Object resolveOrCreateEntity(Class entityClass, String nameVal) {
        String ename = entityClass.getSimpleName();
        for (String field : new String[]{"name", "title"}) {
            try {
                List found = entityManager.createQuery(
                        "SELECT e FROM " + ename + " e WHERE LOWER(e." + field + ") = LOWER(:v)"
                ).setParameter("v", nameVal).getResultList();
                if (!found.isEmpty()) return found.get(0);
            } catch (Exception ignored) {
            }
        }
        try {
            Object obj = entityClass.getDeclaredConstructor().newInstance();
            setSmartProp(obj, nameVal, "setName", "setTitle");
            setSmartProp(obj, "cat-" + Math.abs(nameVal.hashCode()), "setSlug", "setCode");
            entityManager.persist(obj);
            entityManager.flush();
            return obj;
        } catch (Exception e) {
            return null;
        }
    }

    private Map toMap(Object p) {
        Map m = new LinkedHashMap();
        m.put("id", invokeRaw(p, "getId"));
        m.put("name", firstStr(p, "getName", "getTitle"));
        Object catObj = invokeRaw(p, "getCategory");
        if (catObj != null && catObj.getClass().isAnnotationPresent(Entity.class)) {
            m.put("category", firstStr(catObj, "getName", "getTitle"));
        } else {
            m.put("category", catObj != null ? String.valueOf(catObj) : "");
        }
        m.put("brand", firstStr(p, "getBrand", "getManufacturer"));
        m.put("price", invokeRaw(p, "getPrice"));
        m.put("stock", firstObj(p, "getStock", "getStockQuantity", "getQuantity"));
        m.put("imageUrl", firstStr(p, "getImageUrl", "getImage", "getPhotoUrl", "getPictureUrl", "getImgUrl"));
        m.put("description", firstStr(p, "getDescription", "getDetails"));
        return m;
    }

    private void setSmartProp(Object target, Object rawVal, String... setterNames) {
        if (target == null || rawVal == null) return;
        for (String name : setterNames) {
            for (Method m : target.getClass().getMethods()) {
                if (!m.getName().equals(name) || m.getParameterCount() != 1) continue;
                try {
                    Object converted = convertValue(rawVal, m.getParameterTypes()[0]);
                    if (converted != null) {
                        m.invoke(target, converted);
                        return;
                    }
                } catch (Exception ignored) {
                }
            }
        }
    }

    private Object convertValue(Object val, Class targetType) {
        if (targetType.isInstance(val)) return val;
        String s = String.valueOf(val).trim();
        if (targetType == String.class) return s;
        if (targetType.isAnnotationPresent(Entity.class)) {
            return resolveOrCreateEntity(targetType, s.isEmpty() ? "Электроника" : s);
        }
        if (targetType.isEnum()) {
            Object[] constants = targetType.getEnumConstants();
            for (Object c : constants) {
                if (c.toString().equalsIgnoreCase(s)) return c;
            }
            return constants.length != 0 ? constants[0] : null;
        }
        if (targetType == BigDecimal.class) {
            return new BigDecimal(s.isEmpty() ? "0" : s.replaceAll("[^0-9.-]", ""));
        }
        if (targetType == Double.class || targetType == double.class) {
            return Double.parseDouble(s.isEmpty() ? "0" : s.replaceAll("[^0-9.-]", ""));
        }
        if (targetType == Integer.class || targetType == int.class) {
            return (int) Math.round(Double.parseDouble(s.isEmpty() ? "0" : s.replaceAll("[^0-9.-]", "")));
        }
        if (targetType == Long.class || targetType == long.class) {
            return Math.round(Double.parseDouble(s.isEmpty() ? "0" : s.replaceAll("[^0-9.-]", "")));
        }
        if (targetType == Boolean.class || targetType == boolean.class) {
            return Boolean.parseBoolean(s);
        }
        return null;
    }

    private Object invokeRaw(Object target, String method) {
        try {
            return target.getClass().getMethod(method).invoke(target);
        } catch (Exception e) {
            return null;
        }
    }

    private Object firstObj(Object target, String... methods) {
        for (String m : methods) {
            Object v = invokeRaw(target, m);
            if (v != null) return v;
        }
        return 0;
    }

    private String firstStr(Object target, String... methods) {
        for (String m : methods) {
            Object v = invokeRaw(target, m);
            if (v != null && !"null".equalsIgnoreCase(String.valueOf(v))) return String.valueOf(v);
        }
        return "";
    }

    private long toLong(Object v) {
        if (v instanceof Number) return ((Number) v).longValue();
        try {
            return Long.parseLong(String.valueOf(v));
        } catch (Exception e) {
            return 0L;
        }
    }
}
