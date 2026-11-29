package com.nordic.store.config;

import com.nordic.store.model.*;
import com.nordic.store.repository.*;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

@Component
public class DataInitializer implements CommandLineRunner {

    private final UserRepository userRepository;
    private final CategoryRepository categoryRepository;
    private final ProductRepository productRepository;
    private final PromoCodeRepository promoCodeRepository;
    private final ProductReviewRepository reviewRepository;
    private final OrderRepository orderRepository;
    private final PasswordEncoder passwordEncoder;

    public DataInitializer(UserRepository userRepository, CategoryRepository categoryRepository,
                           ProductRepository productRepository, PromoCodeRepository promoCodeRepository,
                           ProductReviewRepository reviewRepository, OrderRepository orderRepository,
                           PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.categoryRepository = categoryRepository;
        this.productRepository = productRepository;
        this.promoCodeRepository = promoCodeRepository;
        this.reviewRepository = reviewRepository;
        this.orderRepository = orderRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(String... args) {
        User admin;
        User buyer;

        if (userRepository.count() == 0) {
            admin = userRepository.save(new User(
                    "Администратор Nordic",
                    "admin@store.com",
                    passwordEncoder.encode("admin123"),
                    "+7 (700) 100-20-30",
                    "г. Алматы, пр. Аль-Фараби, 77/7",
                    Role.ROLE_ADMIN
            ));
            buyer = userRepository.save(new User(
                    "Алексей Смирнов",
                    "user@store.com",
                    passwordEncoder.encode("user123"),
                    "+7 (701) 555-44-33",
                    "г. Алматы, ул. Достык, 132, кв. 45",
                    Role.ROLE_USER
            ));
        } else {
            admin = userRepository.findByEmail("admin@store.com").orElse(null);
            buyer = userRepository.findByEmail("user@store.com").orElse(null);
        }

        if (promoCodeRepository.count() == 0) {
            promoCodeRepository.saveAll(List.of(
                    new PromoCode("WELCOME10", 10, new BigDecimal("5000"), "Скидка 10% на первый заказ от 5 000 ₽", true),
                    new PromoCode("NORDIC15", 15, new BigDecimal("30000"), "Скидка 15% на заказы от 30 000 ₽", true),
                    new PromoCode("PRO20", 20, new BigDecimal("100000"), "Премиум-скидка 20% на технику от 100 000 ₽", true)
            ));
        }

        if (categoryRepository.count() == 0) {
            Category laptops = categoryRepository.save(new Category("Ноутбуки и ПК", "laptops", "Ультрабуки, рабочие станции и моноблоки", "💻", 1));
            Category smartphones = categoryRepository.save(new Category("Смартфоны", "smartphones", "Флагманские и компактные смартфоны", "📱", 2));
            Category audio = categoryRepository.save(new Category("Аудио и звук", "audio", "Наушники с шумоподавлением и акустика", "🎧", 3));
            Category workspace = categoryRepository.save(new Category("Рабочее место", "workspace", "Мониторы, клавиатуры и эргономика", "🖥️", 4));
            Category smarthome = categoryRepository.save(new Category("Умный дом", "smarthome", "Освещение, климат и датчики", "🏡", 5));
            Category wearables = categoryRepository.save(new Category("Носимая электроника", "wearables", "Умные часы и фитнес-трекеры", "⌚", 6));
            Category accessories = categoryRepository.save(new Category("Аксессуары", "accessories", "Зарядные станции, рюкзаки и кабели", "🎒", 7));

            List<Product> savedProducts = productRepository.saveAll(List.of(
                new Product(
                    laptops, "APL-MBA13-M3", "MacBook Air 13 M3 16/512GB Midnight",
                    "Бесшумный ультрабук в тонком алюминиевом корпусе с дисплеем Liquid Retina 13.6 дюйма и автономностью до 18 часов.",
                    "Процессор: Apple M3 (8 ядер CPU, 10 ядер GPU) | ОЗУ: 16 ГБ | SSD: 512 ГБ | Экран: 13.6\" IPS 2560x1664 | Вес: 1.24 кг",
                    new BigDecimal("134900"), new BigDecimal("149900"), 12, "Apple", 4.9, 2,
                    "https://images.unsplash.com/photo-1517336714731-489689fd1ca8?auto=format&fit=crop&w=900&q=80",
                    true
                ),
                new Product(
                    laptops, "ASU-ZB14-OLED", "ASUS Zenbook 14 OLED UX3405",
                    "Лёгкий ноутбук с контрастным OLED-экраном 120 Гц, процессором Intel Core Ultra 7 и металлической отделкой.",
                    "Процессор: Intel Core Ultra 7 155H | ОЗУ: 16 ГБ LPDDR5X | SSD: 1 ТБ | Экран: 14\" 2.8K OLED 120 Гц | Вес: 1.20 кг",
                    new BigDecimal("108500"), new BigDecimal("119000"), 8, "ASUS", 4.8, 1,
                    "https://images.unsplash.com/photo-1593642632823-8f785ba67e45?auto=format&fit=crop&w=900&q=80",
                    true
                ),
                new Product(
                    laptops, "LEN-TP-X1C", "Lenovo ThinkPad X1 Carbon Gen 12",
                    "Эталонный бизнес-ультрабук в корпусе из углеродного волокна с легендарной клавиатурой и защитой корпоративного уровня.",
                    "Процессор: Intel Core Ultra 7 | ОЗУ: 32 ГБ | SSD: 1 ТБ | Экран: 14\" WUXGA матовый | Вес: 1.09 кг",
                    new BigDecimal("159900"), null, 5, "Lenovo", 4.9, 1,
                    "https://images.unsplash.com/photo-1588872657578-7efd1f1555ed?auto=format&fit=crop&w=900&q=80",
                    false
                ),
                new Product(
                    smartphones, "APL-IP16P-256", "iPhone 16 Pro 256GB Natural Titanium",
                    "Титановый корпус пятого поколения, кнопка управления камерой, 5-кратный оптический зум и чип A18 Pro.",
                    "Экран: 6.3\" Super Retina XDR 120 Гц | Чип: Apple A18 Pro | Камера: 48+48+12 Мп | Память: 256 ГБ | Защита: IP68",
                    new BigDecimal("119900"), null, 15, "Apple", 4.9, 1,
                    "https://images.unsplash.com/photo-1695048133142-1a20484d2569?auto=format&fit=crop&w=900&q=80",
                    true
                ),
                new Product(
                    smartphones, "SAM-S24U-512", "Samsung Galaxy S24 Ultra 12/512GB",
                    "Антибликовое стекло Gorilla Armor, встроенное перо S Pen и система камер 200 Мп для максимальной детализации.",
                    "Экран: 6.8\" Dynamic AMOLED 2X QHD+ | Чип: Snapdragon 8 Gen 3 | Камера: 200 Мп | Батарея: 5000 мАч",
                    new BigDecimal("109900"), new BigDecimal("124900"), 9, "Samsung", 4.8, 1,
                    "https://images.unsplash.com/photo-1610945415295-d9bbf067e59c?auto=format&fit=crop&w=900&q=80",
                    false
                ),
                new Product(
                    audio, "SNY-WH1000XM5", "Sony WH-1000XM5 Platinum Silver",
                    "Лидер в классе активного шумоподавления с 8 микрофонами, мягкими амбушюрами и поддержкой кодека LDAC.",
                    "Тип: Полноразмерные беспроводные | Шумоподавление: ANC (2 процессора) | Автономность: до 30 ч | Вес: 250 г",
                    new BigDecimal("34900"), new BigDecimal("39900"), 20, "Sony", 4.9, 2,
                    "https://images.unsplash.com/photo-1618366712010-f4ae9c647dcb?auto=format&fit=crop&w=900&q=80",
                    true
                ),
                new Product(
                    audio, "MRS-STAN3-CRM", "Marshall Stanmore III Cream",
                    "Домашняя акустика в винтажном оформлении с латунными регуляторами высоких и низких частот и широкой звуковой сценой.",
                    "Мощность: 80 Вт (класс D) | Подключение: Bluetooth 5.2, RCA, AUX 3.5 мм | Частоты: 45–20 000 Гц",
                    new BigDecimal("38500"), null, 6, "Marshall", 4.8, 1,
                    "https://images.unsplash.com/photo-1545454675-3531b543be5d?auto=format&fit=crop&w=900&q=80",
                    false
                ),
                new Product(
                    workspace, "KEY-Q1PRO-SLV", "Keychron Q1 Pro Mechanical Keyboard",
                    "Кастомная механическая клавиатура в цельном фрезерованном алюминиевом корпусе с шумоизоляцией Gasket Mount.",
                    "Форм-фактор: 75% (82 клавиши) | Переключатели: Keychron K Pro Red (Hot-Swap) | Подключение: Bluetooth 5.1 / USB-C",
                    new BigDecimal("18900"), new BigDecimal("21500"), 14, "Keychron", 4.9, 1,
                    "https://images.unsplash.com/photo-1595225476474-87563907a212?auto=format&fit=crop&w=900&q=80",
                    true
                ),
                new Product(
                    workspace, "DEL-U2723QE", "Dell UltraSharp U2723QE 27\" 4K IPS Black",
                    "Монитор с глубоким чёрным цветом (контрастность 2000:1), встроенным USB-C хабом на 90 Вт и заводской калибровкой.",
                    "Диагональ: 27\" 3840x2160 | Матрица: IPS Black | Охват: 98% DCI-P3, 100% sRGB | Порты: USB-C 90W, HDMI, DP, RJ45",
                    new BigDecimal("54900"), null, 7, "Dell", 4.9, 1,
                    "https://images.unsplash.com/photo-1527443224154-c4a3942d3acf?auto=format&fit=crop&w=900&q=80",
                    false
                ),
                new Product(
                    workspace, "LOG-MXM3S-GRY", "Logitech MX Master 3S Pale Gray",
                    "Эргономичная беспроводная мышь с электромагнитным колесом MagSpeed и бесшумными кликами для работы с большими таблицами и кодом.",
                    "Сенсор: Darkfield 8000 DPI (работает на стекле) | Кнопки: 7 программируемых | Зарядка: USB-C (до 70 дней)",
                    new BigDecimal("10900"), new BigDecimal("12500"), 22, "Logitech", 4.9, 1,
                    "https://images.unsplash.com/photo-1527864550417-7fd91fc51a46?auto=format&fit=crop&w=900&q=80",
                    false
                ),
                new Product(
                    smarthome, "XMI-LAMP-PRO", "Умная настольная лампа Xiaomi Mi Lamp Pro",
                    "Мягкий равномерный свет без пульсаций с регулировкой температуры 2500K–4800K и управлением через Apple HomeKit.",
                    "Световой поток: 700 лм | Индекс цветопередачи: Ra95 | Интеграция: Apple HomeKit, Mi Home, Алиса",
                    new BigDecimal("6490"), new BigDecimal("7900"), 25, "Xiaomi", 4.7, 1,
                    "https://images.unsplash.com/photo-1507473885765-e6ed057f782c?auto=format&fit=crop&w=900&q=80",
                    false
                ),
                new Product(
                    smarthome, "DYS-PH04-WHT", "Климатический комплекс Dyson Purifier Humidify",
                    "Очищает воздух от 99.95% аллергенов через герметичный HEPA H13 фильтр и поддерживает комфортную влажность без белого налёта.",
                    "Площадь: до 40 м² | Фильтрация: HEPA H13 + угольный | УФ-очистка воды | Управление: приложение MyDyson",
                    new BigDecimal("62900"), null, 4, "Dyson", 4.8, 1,
                    "https://images.unsplash.com/photo-1585771724684-38269d6639fd?auto=format&fit=crop&w=900&q=80",
                    false
                ),
                new Product(
                    wearables, "APL-AWU2-49", "Apple Watch Ultra 2 49mm Titanium",
                    "Корпус из аэрокосмического титана, сапфировое стекло, двухчастотный GPS и до 72 часов работы в режиме энергосбережения.",
                    "Корпус: Титан 49 мм | Яркость экрана: до 3000 нит | Водонепроницаемость: WR100 (дайвинг до 40 м) | Связь: GPS + LTE",
                    new BigDecimal("79900"), new BigDecimal("86900"), 7, "Apple", 4.9, 1,
                    "https://images.unsplash.com/photo-1434493789847-2f02dc6ca35d?auto=format&fit=crop&w=900&q=80",
                    true
                ),
                new Product(
                    accessories, "PKD-EDB20-ASH", "Рюкзак Peak Design Everyday Backpack 20L Ash",
                    "Продуманная организация для ноутбука, камеры и аксессуаров из переработанного водостойкого нейлона 400D.",
                    "Объём: 20 литров | Отсек для ноутбука: до 16 дюймов | Молнии: влагозащищённые UltraZip | Вес: 1.66 кг",
                    new BigDecimal("24900"), new BigDecimal("27900"), 11, "Peak Design", 4.9, 1,
                    "https://images.unsplash.com/photo-1553062407-98eeb64c6a62?auto=format&fit=crop&w=900&q=80",
                    false
                ),
                new Product(
                    accessories, "BLK-BC3IN1-QI2", "Док-станция Belkin BoostCharge Pro 3-in-1 Qi2",
                    "Магнитная зарядная станция с поддержкой стандарта Qi2 (15 Вт) для одновременной зарядки смартфона, часов и наушников.",
                    "Мощность: 15 Вт (Qi2) + 5 Вт + 5 Вт | Материал: матовый поликарбонат и стальное основание | Блок питания 36W в комплекте",
                    new BigDecimal("12900"), null, 18, "Belkin", 4.7, 1,
                    "https://images.unsplash.com/photo-1615526675159-e248c3021d3f?auto=format&fit=crop&w=900&q=80",
                    false
                )
            ));

            if (buyer != null && admin != null && !savedProducts.isEmpty()) {
                reviewRepository.saveAll(List.of(
                    new ProductReview(savedProducts.get(0), buyer, 5, "Отличный ноутбук для разработки: совершенно тихий, батарея реально держит два рабочих дня."),
                    new ProductReview(savedProducts.get(0), admin, 5, "Лёгкий и быстрый, экран очень комфортный для глаз даже при длительной работе с текстом."),
                    new ProductReview(savedProducts.get(5), buyer, 5, "Шумоподавление в самолёте и офисе на высшем уровне, не давят на голову."),
                    new ProductReview(savedProducts.get(7), buyer, 5, "Приятный глухой тайпинг из коробки, тяжёлый алюминиевый корпус не скользит по столу.")
                ));

                Order demoOrder = new Order();
                demoOrder.setOrderNumber("ORD-2026-1001");
                demoOrder.setUser(buyer);
                demoOrder.setDeliveryAddress("г. Алматы, ул. Достык, 132, кв. 45");
                demoOrder.setPhone("+7 (701) 555-44-33");
                demoOrder.setPaymentMethod("Картой онлайн");
                demoOrder.setStatus("ДОСТАВЛЕН");
                demoOrder.setPromoCode("WELCOME10");
                demoOrder.setDiscountAmount(new BigDecimal("3490.00"));
                demoOrder.setTotalAmount(new BigDecimal("31410.00"));

                OrderItem item = new OrderItem();
                item.setOrder(demoOrder);
                item.setProduct(savedProducts.get(5));
                item.setQuantity(1);
                item.setPriceAtPurchase(savedProducts.get(5).getPrice());
                demoOrder.getItems().add(item);

                orderRepository.save(demoOrder);
            }
        }
    }
}
