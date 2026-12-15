package com.example.skyprofit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.StringUtils;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;

/**
 * Thread-safe Bazaar pricing manager with rolling price-trend tracking & spike detection.
 * Supports: "fakepixel" (live GUI scrape), "hybrid" (API + Fakepixel override), and "api".
 */
public class BazaarApi {

    public static class Product {
        public String id;
        public String displayName;
        public double instantBuy;   // lowest sell offer (what you pay to instabuy)
        public double instantSell;  // highest buy order (what you get to instasell)
        public double buyWeek;
        public double sellWeek;
        public int buyOrders;
        public int sellOrders;
        public long scrapedAt;      // >0 if captured directly from Fakepixel GUI
    }

    public static class PriceTrend {
        public double avgBuy;
        public double avgSell;
        public int samples;
    }

    public static class Flip {
        public Product p;
        public String name;
        public double buyAt;
        public double sellAt;
        public double net;
        public double pct;
        public double perHour;
        public double score;
        public int trend;       // +1 rising, -1 falling, 0 steady
        public boolean isSpike; // true if price jumped sharply above session average
    }

    public static class CraftFlip {
        public String inputId;
        public String outputId;
        public String name;
        public int ratio;
        public double cost;
        public double sellAt;
        public double profit;
        public double pct;
    }

    public static class NpcFlip {
        public String id;
        public String name;
        public double buyAt;
        public double npcPrice;
        public double profit;
        public double pct;
    }

    private static final Map<String, String> SPECIAL_NAMES = new HashMap<String, String>();
    private static final Map<String, String> REVERSE_NAMES = new HashMap<String, String>();
    private static final Map<String, Double> NPC_PRICES = new HashMap<String, Double>();
    private static final List<String[]> CRAFT_RECIPES = new ArrayList<String[]>();

    static {
        SPECIAL_NAMES.put("INK_SACK:3", "Cocoa Beans");
        SPECIAL_NAMES.put("INK_SACK:4", "Lapis Lazuli");
        SPECIAL_NAMES.put("LOG", "Oak Log");
        SPECIAL_NAMES.put("LOG:1", "Spruce Log");
        SPECIAL_NAMES.put("LOG:2", "Birch Log");
        SPECIAL_NAMES.put("LOG:3", "Jungle Log");
        SPECIAL_NAMES.put("LOG_2", "Acacia Log");
        SPECIAL_NAMES.put("LOG_2:1", "Dark Oak Log");
        SPECIAL_NAMES.put("RAW_FISH:1", "Raw Salmon");
        SPECIAL_NAMES.put("RAW_FISH:2", "Clownfish");
        SPECIAL_NAMES.put("RAW_FISH:3", "Pufferfish");
        SPECIAL_NAMES.put("POTATO_ITEM", "Potato");
        SPECIAL_NAMES.put("CARROT_ITEM", "Carrot");
        SPECIAL_NAMES.put("NETHER_STALK", "Nether Wart");
        SPECIAL_NAMES.put("ENCHANTED_NETHER_STALK", "Enchanted Nether Wart");
        SPECIAL_NAMES.put("MUTANT_NETHER_STALK", "Mutant Nether Wart");

        for (Map.Entry<String, String> e : SPECIAL_NAMES.entrySet()) {
            REVERSE_NAMES.put(e.getValue().toLowerCase(Locale.ROOT), e.getKey());
        }

        // Common SkyBlock / Fakepixel NPC sell values (coins per unit)
        NPC_PRICES.put("CORRUPTED_FRAGMENT", 20.0);
        NPC_PRICES.put("SULPHUR_ORE", 10.0);
        NPC_PRICES.put("ENCHANTED_SNOW_BLOCK", 600.0);
        NPC_PRICES.put("ENCHANTED_CLAY_BALL", 480.0);
        NPC_PRICES.put("ENCHANTED_DIAMOND", 1280.0);
        NPC_PRICES.put("ENCHANTED_DIAMOND_BLOCK", 204800.0);
        NPC_PRICES.put("ENCHANTED_IRON", 480.0);
        NPC_PRICES.put("ENCHANTED_IRON_BLOCK", 76800.0);
        NPC_PRICES.put("ENCHANTED_GOLD", 640.0);
        NPC_PRICES.put("ENCHANTED_GOLD_BLOCK", 102400.0);
        NPC_PRICES.put("ENCHANTED_EMERALD", 960.0);
        NPC_PRICES.put("ENCHANTED_EMERALD_BLOCK", 153600.0);
        NPC_PRICES.put("ENCHANTED_SUGAR", 320.0);
        NPC_PRICES.put("ENCHANTED_SUGAR_CANE", 51200.0);
        NPC_PRICES.put("ENCHANTED_SLIME_BALL", 800.0);
        NPC_PRICES.put("ENCHANTED_SLIME_BLOCK", 128000.0);
        NPC_PRICES.put("ENCHANTED_SULPHUR", 1600.0);
        NPC_PRICES.put("ENCHANTED_MAGMA_CREAM", 1280.0);
        NPC_PRICES.put("ENCHANTED_BLAZE_POWDER", 1440.0);
        NPC_PRICES.put("ENCHANTED_BLAZE_ROD", 230400.0);
        NPC_PRICES.put("ENCHANTED_ENDER_PEARL", 140.0);
        NPC_PRICES.put("ENCHANTED_OBSIDIAN", 1920.0);
        NPC_PRICES.put("ENCHANTED_GLOWSTONE_DUST", 320.0);
        NPC_PRICES.put("ENCHANTED_REDSTONE", 160.0);
        NPC_PRICES.put("ENCHANTED_REDSTONE_BLOCK", 25600.0);
        NPC_PRICES.put("ENCHANTED_LAPIS_LAZULI", 160.0);
        NPC_PRICES.put("ENCHANTED_LAPIS_LAZULI_BLOCK", 25600.0);
        NPC_PRICES.put("ENCHANTED_COAL", 320.0);
        NPC_PRICES.put("ENCHANTED_COAL_BLOCK", 51200.0);
        NPC_PRICES.put("ENCHANTED_COBBLESTONE", 160.0);
        NPC_PRICES.put("ENCHANTED_ICE", 80.0);
        NPC_PRICES.put("ENCHANTED_PACKED_ICE", 12800.0);
        NPC_PRICES.put("ENCHANTED_NETHER_STALK", 640.0);
        NPC_PRICES.put("MUTANT_NETHER_STALK", 102400.0);
        NPC_PRICES.put("ENCHANTED_MELON", 320.0);
        NPC_PRICES.put("ENCHANTED_MELON_BLOCK", 51200.0);
        NPC_PRICES.put("ENCHANTED_PUMPKIN", 1600.0);
        NPC_PRICES.put("POLISHED_PUMPKIN", 256000.0);
        NPC_PRICES.put("ENCHANTED_MUTTON", 800.0);
        NPC_PRICES.put("ENCHANTED_COOKED_MUTTON", 128000.0);
        NPC_PRICES.put("ENCHANTED_PORK", 800.0);
        NPC_PRICES.put("ENCHANTED_GRILLED_PORK", 128000.0);

        // Bazaar Craft Flips: [inputId, outputId, ratio]
        CRAFT_RECIPES.add(new String[]{"COBBLESTONE", "ENCHANTED_COBBLESTONE", "160"});
        CRAFT_RECIPES.add(new String[]{"COAL", "ENCHANTED_COAL", "160"});
        CRAFT_RECIPES.add(new String[]{"ENCHANTED_COAL", "ENCHANTED_COAL_BLOCK", "160"});
        CRAFT_RECIPES.add(new String[]{"IRON_INGOT", "ENCHANTED_IRON", "160"});
        CRAFT_RECIPES.add(new String[]{"ENCHANTED_IRON", "ENCHANTED_IRON_BLOCK", "160"});
        CRAFT_RECIPES.add(new String[]{"GOLD_INGOT", "ENCHANTED_GOLD", "160"});
        CRAFT_RECIPES.add(new String[]{"ENCHANTED_GOLD", "ENCHANTED_GOLD_BLOCK", "160"});
        CRAFT_RECIPES.add(new String[]{"DIAMOND", "ENCHANTED_DIAMOND", "160"});
        CRAFT_RECIPES.add(new String[]{"ENCHANTED_DIAMOND", "ENCHANTED_DIAMOND_BLOCK", "160"});
        CRAFT_RECIPES.add(new String[]{"EMERALD", "ENCHANTED_EMERALD", "160"});
        CRAFT_RECIPES.add(new String[]{"ENCHANTED_EMERALD", "ENCHANTED_EMERALD_BLOCK", "160"});
        CRAFT_RECIPES.add(new String[]{"REDSTONE", "ENCHANTED_REDSTONE", "160"});
        CRAFT_RECIPES.add(new String[]{"ENCHANTED_REDSTONE", "ENCHANTED_REDSTONE_BLOCK", "160"});
        CRAFT_RECIPES.add(new String[]{"INK_SACK:4", "ENCHANTED_LAPIS_LAZULI", "160"});
        CRAFT_RECIPES.add(new String[]{"ENCHANTED_LAPIS_LAZULI", "ENCHANTED_LAPIS_LAZULI_BLOCK", "160"});
        CRAFT_RECIPES.add(new String[]{"QUARTZ", "ENCHANTED_QUARTZ", "160"});
        CRAFT_RECIPES.add(new String[]{"ENCHANTED_QUARTZ", "ENCHANTED_QUARTZ_BLOCK", "160"});
        CRAFT_RECIPES.add(new String[]{"OBSIDIAN", "ENCHANTED_OBSIDIAN", "160"});
        CRAFT_RECIPES.add(new String[]{"GLOWSTONE_DUST", "ENCHANTED_GLOWSTONE_DUST", "160"});
        CRAFT_RECIPES.add(new String[]{"ENCHANTED_GLOWSTONE_DUST", "ENCHANTED_GLOWSTONE", "192"});
        CRAFT_RECIPES.add(new String[]{"MITHRIL_ORE", "ENCHANTED_MITHRIL", "160"});
        CRAFT_RECIPES.add(new String[]{"TITANIUM_ORE", "ENCHANTED_TITANIUM", "160"});
        CRAFT_RECIPES.add(new String[]{"HARD_STONE", "ENCHANTED_HARD_STONE", "576"});
        CRAFT_RECIPES.add(new String[]{"ICE", "ENCHANTED_ICE", "160"});
        CRAFT_RECIPES.add(new String[]{"ENCHANTED_ICE", "ENCHANTED_PACKED_ICE", "160"});
        CRAFT_RECIPES.add(new String[]{"SLIME_BALL", "ENCHANTED_SLIME_BALL", "160"});
        CRAFT_RECIPES.add(new String[]{"ENCHANTED_SLIME_BALL", "ENCHANTED_SLIME_BLOCK", "160"});
        CRAFT_RECIPES.add(new String[]{"MAGMA_CREAM", "ENCHANTED_MAGMA_CREAM", "160"});
        CRAFT_RECIPES.add(new String[]{"SUGAR_CANE", "ENCHANTED_SUGAR", "160"});
        CRAFT_RECIPES.add(new String[]{"ENCHANTED_SUGAR", "ENCHANTED_SUGAR_CANE", "160"});
        CRAFT_RECIPES.add(new String[]{"POTATO_ITEM", "ENCHANTED_POTATO", "160"});
        CRAFT_RECIPES.add(new String[]{"ENCHANTED_POTATO", "ENCHANTED_BAKED_POTATO", "160"});
        CRAFT_RECIPES.add(new String[]{"CARROT_ITEM", "ENCHANTED_CARROT", "160"});
        CRAFT_RECIPES.add(new String[]{"NETHER_STALK", "ENCHANTED_NETHER_STALK", "160"});
        CRAFT_RECIPES.add(new String[]{"ENCHANTED_NETHER_STALK", "MUTANT_NETHER_STALK", "160"});
        CRAFT_RECIPES.add(new String[]{"MELON", "ENCHANTED_MELON", "160"});
        CRAFT_RECIPES.add(new String[]{"ENCHANTED_MELON", "ENCHANTED_MELON_BLOCK", "160"});
        CRAFT_RECIPES.add(new String[]{"PUMPKIN", "ENCHANTED_PUMPKIN", "160"});
        CRAFT_RECIPES.add(new String[]{"ENCHANTED_PUMPKIN", "POLISHED_PUMPKIN", "160"});
        CRAFT_RECIPES.add(new String[]{"INK_SACK:3", "ENCHANTED_COCOA", "160"});
        CRAFT_RECIPES.add(new String[]{"LEATHER", "ENCHANTED_LEATHER", "576"});
        CRAFT_RECIPES.add(new String[]{"MUTTON", "ENCHANTED_MUTTON", "160"});
        CRAFT_RECIPES.add(new String[]{"ENCHANTED_MUTTON", "ENCHANTED_COOKED_MUTTON", "160"});
        CRAFT_RECIPES.add(new String[]{"PORK", "ENCHANTED_PORK", "160"});
        CRAFT_RECIPES.add(new String[]{"ENCHANTED_PORK", "ENCHANTED_GRILLED_PORK", "160"});
        CRAFT_RECIPES.add(new String[]{"STRING", "ENCHANTED_STRING", "192"});
        CRAFT_RECIPES.add(new String[]{"ENDER_PEARL", "ENCHANTED_ENDER_PEARL", "20"});
        CRAFT_RECIPES.add(new String[]{"BLAZE_ROD", "ENCHANTED_BLAZE_POWDER", "160"});
        CRAFT_RECIPES.add(new String[]{"ENCHANTED_BLAZE_POWDER", "ENCHANTED_BLAZE_ROD", "160"});
    }

    private final File localCacheFile;
    private final Object cacheLock = new Object();
    private final Map<String, Product> fakepixelCache = new ConcurrentHashMap<String, Product>();
    private final Map<String, PriceTrend> trends = new ConcurrentHashMap<String, PriceTrend>();
    private volatile Map<String, Product> apiProducts = Collections.emptyMap();
    private volatile Map<String, Product> products = Collections.emptyMap();
    private volatile Map<String, Product> displayNameIndex = Collections.emptyMap();
    private volatile List<Flip> flips = Collections.emptyList();
    private volatile List<CraftFlip> craftFlips = Collections.emptyList();
    private volatile List<NpcFlip> npcFlips = Collections.emptyList();
    private volatile long lastUpdated = 0;
    private volatile String lastError = null;
    private volatile String lastAlertedId = "";
    private volatile boolean cacheDirty = false;
    private volatile long lastCacheSaveMs = 0;
    private ScheduledExecutorService executor;
    private ScheduledFuture<?> scheduledTask;
    private int currentIntervalSec = -1;

    public BazaarApi(File configDir) {
        this.localCacheFile = new File(configDir, "skyprofit_fakepixel_prices.json");
        loadLocalCache();
    }

    public static double getNpcPrice(String id) {
        if (id == null) return 0;
        Double v = NPC_PRICES.get(id.toUpperCase(Locale.ROOT));
        return v != null ? v : 0;
    }

    public static String normalizeToId(String displayName) {
        if (displayName == null) return "";
        String lower = displayName.trim().toLowerCase(Locale.ROOT);
        if (REVERSE_NAMES.containsKey(lower)) return REVERSE_NAMES.get(lower);
        return lower.replaceAll("[^a-z0-9: ]", "").trim().replaceAll("\\s+", "_").toUpperCase(Locale.ROOT);
    }

    public int getFakepixelItemCount() {
        return fakepixelCache.size();
    }

    public void clearFakepixelCache() {
        fakepixelCache.clear();
        trends.clear();
        saveLocalCacheNow();
        rebuildMergedProducts();
    }

    private void updateTrend(Product p) {
        if (p == null || p.id == null || p.instantBuy <= 0 || p.instantSell <= 0) return;
        PriceTrend t = trends.get(p.id);
        if (t == null) {
            t = new PriceTrend();
            t.avgBuy = p.instantBuy;
            t.avgSell = p.instantSell;
            t.samples = 1;
            trends.put(p.id, t);
        } else {
            double alpha = 0.25;
            t.avgBuy = t.avgBuy * (1.0 - alpha) + p.instantBuy * alpha;
            t.avgSell = t.avgSell * (1.0 - alpha) + p.instantSell * alpha;
            t.samples++;
        }
    }

    public int getTrendDirection(Product p) {
        if (p == null || p.id == null) return 0;
        PriceTrend t = trends.get(p.id);
        if (t == null || t.samples < 2 || t.avgSell <= 0) return 0;
        double ratio = p.instantSell / t.avgSell;
        if (ratio >= 1.03) return 1;
        if (ratio <= 0.97) return -1;
        return 0;
    }

    public boolean isPriceSpike(Product p, Config c) {
        if (p == null || p.id == null || c == null) return false;
        PriceTrend t = trends.get(p.id);
        if (t == null || t.samples < 2 || t.avgBuy <= 0) return false;
        double limit = 1.0 + c.spikeThresholdPercent / 100.0;
        return (p.instantBuy > t.avgBuy * limit) || (p.instantSell > t.avgSell * limit);
    }

    /** Copy-on-write update so readers never see half-mutated Product instances. */
    public boolean recordFakepixelPrice(String displayName, String nbtId, double instantBuy, double instantSell, double weeklyVolume) {
        if (displayName == null || displayName.trim().isEmpty()) return false;
        if (instantBuy <= 0 && instantSell <= 0) return false;

        String id = (nbtId != null && !nbtId.trim().isEmpty())
                ? nbtId.trim().toUpperCase(Locale.ROOT)
                : normalizeToId(displayName);
        if (id.isEmpty()) return false;

        Product existing = fakepixelCache.get(id);
        Product p = new Product();
        p.id = id;
        p.displayName = displayName.trim();
        p.instantBuy = instantBuy > 0 ? instantBuy : (existing != null ? existing.instantBuy : 0);
        p.instantSell = instantSell > 0 ? instantSell : (existing != null ? existing.instantSell : 0);

        if (weeklyVolume > 0) {
            p.buyWeek = weeklyVolume;
            p.sellWeek = weeklyVolume;
        } else if (existing != null && existing.buyWeek > 0) {
            p.buyWeek = existing.buyWeek;
            p.sellWeek = existing.sellWeek;
        } else {
            double defHourly = Math.max(SkyProfit.config != null ? SkyProfit.config.minHourlyVolume : 300.0, 350.0);
            p.buyWeek = defHourly * 168.0;
            p.sellWeek = defHourly * 168.0;
        }
        p.buyOrders = existing != null ? Math.max(1, existing.buyOrders) : 1;
        p.sellOrders = existing != null ? Math.max(1, existing.sellOrders) : 1;
        p.scrapedAt = System.currentTimeMillis();

        fakepixelCache.put(id, p);
        updateTrend(p);
        cacheDirty = true;
        lastUpdated = p.scrapedAt;
        lastError = null;
        return true;
    }

    public void flushFakepixelUpdates(boolean forceSave) {
        rebuildMergedProducts();
        long now = System.currentTimeMillis();
        if (cacheDirty && (forceSave || now - lastCacheSaveMs > 5000)) {
            saveLocalCacheNow();
        }
    }

    private void loadLocalCache() {
        synchronized (cacheLock) {
            if (!localCacheFile.exists()) return;
            Reader r = null;
            try {
                r = new FileReader(localCacheFile);
                Type mapType = new TypeToken<Map<String, Product>>() {}.getType();
                Map<String, Product> loaded = new Gson().fromJson(r, mapType);
                if (loaded != null) {
                    fakepixelCache.clear();
                    for (Map.Entry<String, Product> en : loaded.entrySet()) {
                        Product p = en.getValue();
                        if (en.getKey() != null && p != null && p.id != null && !p.id.isEmpty()) {
                            fakepixelCache.put(en.getKey(), p);
                            updateTrend(p);
                        }
                    }
                    if (!fakepixelCache.isEmpty()) {
                        lastUpdated = localCacheFile.lastModified();
                    }
                }
            } catch (Exception ignored) {
            } finally {
                try { if (r != null) r.close(); } catch (Exception ignored) { }
            }
        }
    }

    private void saveLocalCacheNow() {
        synchronized (cacheLock) {
            File tmp = new File(localCacheFile.getParentFile(), localCacheFile.getName() + ".tmp");
            Map<String, Product> snapshot = new HashMap<String, Product>(fakepixelCache);
            Writer w = null;
            try {
                w = new FileWriter(tmp);
                new GsonBuilder().setPrettyPrinting().create().toJson(snapshot, w);
                w.flush();
                w.close();
                w = null;
                if (localCacheFile.exists()) localCacheFile.delete();
                tmp.renameTo(localCacheFile);
                cacheDirty = false;
                lastCacheSaveMs = System.currentTimeMillis();
            } catch (Exception ignored) {
                try { if (w != null) w.close(); } catch (Exception ignored2) { }
            }
        }
    }

    public Product getProduct(String id) {
        if (id == null) return null;
        return products.get(id.toUpperCase(Locale.ROOT));
    }

    public Product findProduct(ItemStack stack) {
        if (stack == null || products.isEmpty()) return null;
        if (stack.hasTagCompound()) {
            NBTTagCompound tag = stack.getTagCompound();
            if (tag.hasKey("ExtraAttributes", 10)) {
                NBTTagCompound extra = tag.getCompoundTag("ExtraAttributes");
                if (extra.hasKey("id", 8)) {
                    String sbId = extra.getString("id");
                    if (sbId != null && !sbId.isEmpty()) {
                        Product byId = products.get(sbId);
                        if (byId != null) return byId;
                        byId = products.get(sbId.toUpperCase(Locale.ROOT));
                        if (byId != null) return byId;
                    }
                }
            }
        }
        String rawName = StringUtils.stripControlCodes(stack.getDisplayName());
        if (rawName == null || rawName.isEmpty()) return null;
        String cleanName = rawName.replaceAll("(?i)^\\d+x\\s+", "").replaceAll("(?i)\\s*(?:x\\d+|\\(\\d+\\))$", "").trim();
        return findByDisplayName(cleanName);
    }

    public Product findByDisplayName(String cleanName) {
        if (cleanName == null || cleanName.isEmpty() || products.isEmpty()) return null;
        String lower = cleanName.trim().toLowerCase(Locale.ROOT);
        if (REVERSE_NAMES.containsKey(lower)) {
            Product p = products.get(REVERSE_NAMES.get(lower));
            if (p != null) return p;
        }
        Product indexed = displayNameIndex.get(lower);
        if (indexed != null) return indexed;
        String guessId = lower.replace(' ', '_').toUpperCase(Locale.ROOT);
        return products.get(guessId);
    }

    public void start() {
        rebuildMergedProducts();
        if (executor == null) {
            executor = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "SkyProfit-Bazaar");
                    t.setDaemon(true);
                    return t;
                }
            });
        }
        rescheduleIfNeeded();
    }

    public void rescheduleIfNeeded() {
        if (executor == null) return;
        int every = Math.max(5, SkyProfit.config.refreshSeconds);
        if (every == currentIntervalSec && scheduledTask != null && !scheduledTask.isCancelled()) return;
        if (scheduledTask != null) scheduledTask.cancel(false);
        currentIntervalSec = every;
        scheduledTask = executor.scheduleWithFixedDelay(new Runnable() {
            public void run() { refresh(); }
        }, 0, every, TimeUnit.SECONDS);
    }

    public void refreshNow() {
        if ("fakepixel".equalsIgnoreCase(SkyProfit.config.dataSource)) {
            lastError = null;
            rebuildMergedProducts();
            return;
        }
        if (executor != null) {
            executor.execute(new Runnable() {
                public void run() { refresh(); }
            });
        }
    }

    public void recompute() {
        if ("fakepixel".equalsIgnoreCase(SkyProfit.config.dataSource)) {
            lastError = null;
        }
        rebuildMergedProducts();
    }

    public Map<String, Product> getProducts() { return products; }
    public List<Flip> getFlips() { return flips; }
    public List<CraftFlip> getCraftFlips() { return craftFlips; }
    public List<NpcFlip> getNpcFlips() { return npcFlips; }
    public long getLastUpdated() { return lastUpdated; }
    public String getLastError() { return lastError; }

    private void rebuildMergedProducts() {
        Config c = SkyProfit.config;
        Map<String, Product> merged = new HashMap<String, Product>();
        String src = c != null && c.dataSource != null ? c.dataSource.toLowerCase(Locale.ROOT) : "fakepixel";

        if (src.equals("api") || src.equals("hybrid")) {
            merged.putAll(apiProducts);
        }
        if (src.equals("fakepixel") || src.equals("hybrid")) {
            merged.putAll(fakepixelCache);
        }

        Map<String, Product> nameIdx = new HashMap<String, Product>();
        for (Product p : merged.values()) {
            nameIdx.put(prettyName(p.id).toLowerCase(Locale.ROOT), p);
            if (p.displayName != null && !p.displayName.isEmpty()) {
                nameIdx.put(p.displayName.toLowerCase(Locale.ROOT), p);
            }
        }

        products = merged;
        displayNameIndex = nameIdx;
        if (c != null) {
            List<Flip> ranked = computeFlips(merged, c);
            flips = ranked;
            craftFlips = computeCraftFlips(merged, c);
            npcFlips = computeNpcFlips(merged);
            checkAlert(c, ranked);
            if (SkyProfit.orderWatcher != null) {
                SkyProfit.orderWatcher.checkAgainstMarket(merged);
            }
        }
    }

    private void checkAlert(Config c, List<Flip> ranked) {
        if (c.alertEnabled && !ranked.isEmpty()) {
            Flip top = ranked.get(0);
            if (!top.isSpike && top.net >= c.alertMinProfit && top.pct >= c.alertMinPercent && !top.p.id.equals(lastAlertedId)) {
                lastAlertedId = top.p.id;
                SkyProfit.pendingAlert = top;
            }
        }
    }

    private void refresh() {
        Config c = SkyProfit.config;
        if (c == null) return;
        if ("fakepixel".equalsIgnoreCase(c.dataSource)) {
            lastError = null;
            if (cacheDirty) saveLocalCacheNow();
            return;
        }

        HttpURLConnection con = null;
        try {
            con = (HttpURLConnection) new URL(c.bazaarUrl).openConnection();
            con.setConnectTimeout(8000);
            con.setReadTimeout(12000);
            con.setRequestProperty("User-Agent", "SkyProfit/6.3");
            con.setRequestProperty("Accept-Encoding", "gzip");
            int code = con.getResponseCode();
            if (code != 200) throw new Exception("HTTP " + code);

            InputStream stream = con.getInputStream();
            String enc = con.getContentEncoding();
            if (enc != null && enc.toLowerCase(Locale.ROOT).contains("gzip")) {
                stream = new GZIPInputStream(stream);
            }

            Reader r = new InputStreamReader(stream, "UTF-8");
            JsonObject root;
            try {
                root = new JsonParser().parse(r).getAsJsonObject();
            } finally {
                r.close();
            }
            if (root.has("success") && !root.get("success").getAsBoolean()) {
                String cause = root.has("cause") ? root.get("cause").getAsString() : "API success=false";
                throw new Exception(cause);
            }
            JsonObject all = root.getAsJsonObject("products");
            if (all == null) throw new Exception("no 'products' in response");

            Map<String, Product> map = new HashMap<String, Product>();
            for (Map.Entry<String, JsonElement> en : all.entrySet()) {
                if (!en.getValue().isJsonObject()) continue;
                JsonObject o = en.getValue().getAsJsonObject();
                JsonObject q = o.has("quick_status") && o.get("quick_status").isJsonObject()
                        ? o.getAsJsonObject("quick_status") : new JsonObject();
                Product p = new Product();
                p.id = en.getKey();
                p.instantBuy = firstPrice(o, "buy_summary", num(q, "buyPrice"));
                p.instantSell = firstPrice(o, "sell_summary", num(q, "sellPrice"));
                p.buyWeek = num(q, "buyMovingWeek");
                p.sellWeek = num(q, "sellMovingWeek");
                p.buyOrders = (int) num(q, "buyOrders");
                p.sellOrders = (int) num(q, "sellOrders");
                map.put(p.id, p);
                updateTrend(p);
            }
            apiProducts = map;
            lastUpdated = System.currentTimeMillis();
            lastError = null;
            rebuildMergedProducts();
        } catch (javax.net.ssl.SSLHandshakeException ssl) {
            lastError = "SSL error (use Java 8u301+ / Temurin 8)";
        } catch (Exception e) {
            lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
        } finally {
            if (con != null) con.disconnect();
        }
    }

    private static double num(JsonObject o, String k) {
        if (o == null || !o.has(k) || o.get(k).isJsonNull()) return 0;
        try { return o.get(k).getAsDouble(); } catch (Exception e) { return 0; }
    }

    private static double firstPrice(JsonObject o, String key, double fallback) {
        try {
            if (o.has(key) && o.get(key).isJsonArray()) {
                JsonArray a = o.getAsJsonArray(key);
                if (a.size() > 0) {
                    double v = num(a.get(0).getAsJsonObject(), "pricePerUnit");
                    if (v > 0) return v;
                }
            }
        } catch (Exception ignored) { }
        return fallback;
    }

    private List<Flip> computeFlips(Map<String, Product> map, final Config c) {
        List<Flip> out = new ArrayList<Flip>();
        Set<String> blocked = new HashSet<String>();
        if (c.blacklist != null) {
            for (String b : c.blacklist) blocked.add(b.toUpperCase(Locale.ROOT));
        }
        double keep = 1.0 - c.taxPercent / 100.0;
        for (Product p : map.values()) {
            if (blocked.contains(p.id.toUpperCase(Locale.ROOT))) continue;
            if (p.instantBuy <= 0 || p.instantSell <= 0) continue;
            if (p.scrapedAt == 0 && p.buyOrders <= 0 && p.sellOrders <= 0 && (p.buyWeek <= 0 || p.sellWeek <= 0)) continue;
            double buyAt = p.instantSell + 0.1;
            double sellAt = p.instantBuy - 0.1;
            double net = sellAt * keep - buyAt;
            if (net <= 0 || buyAt < c.minBuyPrice) continue;
            if (c.purseFilterEnabled && SkyProfit.scoreboard != null && SkyProfit.scoreboard.currentPurse > 0
                    && buyAt > SkyProfit.scoreboard.currentPurse) continue;
            double pct = net / buyAt * 100.0;
            if (c.maxSpreadPercent > 0 && pct > c.maxSpreadPercent) continue;
            double perHour = Math.min(p.buyWeek, p.sellWeek) / 168.0;
            if (p.scrapedAt == 0 && perHour < c.minHourlyVolume) continue;

            Flip f = new Flip();
            f.p = p;
            f.name = (p.displayName != null && !p.displayName.isEmpty()) ? p.displayName : prettyName(p.id);
            f.buyAt = buyAt;
            f.sellAt = sellAt;
            f.net = net;
            f.pct = pct;
            f.perHour = Math.max(1.0, perHour);
            f.score = net * Math.min(f.perHour, c.volumeCap);
            f.trend = getTrendDirection(p);
            f.isSpike = isPriceSpike(p, c);
            out.add(f);
        }
        final String sort = c.sortBy == null ? "score" : c.sortBy.toLowerCase(Locale.ROOT);
        Collections.sort(out, new Comparator<Flip>() {
            public int compare(Flip a, Flip b) {
                double x, y;
                if (sort.equals("margin")) { x = a.net; y = b.net; }
                else if (sort.equals("percent")) { x = a.pct; y = b.pct; }
                else if (sort.equals("volume")) { x = a.perHour; y = b.perHour; }
                else { x = a.score; y = b.score; }
                return Double.compare(y, x);
            }
        });
        return out;
    }

    private List<CraftFlip> computeCraftFlips(Map<String, Product> map, Config c) {
        List<CraftFlip> out = new ArrayList<CraftFlip>();
        double keep = 1.0 - c.taxPercent / 100.0;
        for (String[] rec : CRAFT_RECIPES) {
            Product in = map.get(rec[0]);
            Product outP = map.get(rec[1]);
            if (in == null || outP == null) continue;
            if (in.instantSell <= 0 || outP.instantBuy <= 0) continue;
            if (in.scrapedAt == 0 && outP.scrapedAt == 0) {
                double inHr = Math.min(in.buyWeek, in.sellWeek) / 168.0;
                double outHr = Math.min(outP.buyWeek, outP.sellWeek) / 168.0;
                if (inHr < 10 || outHr < 1) continue;
            }
            int ratio = Integer.parseInt(rec[2]);
            double cost = (in.instantSell + 0.1) * ratio;
            double sellAt = outP.instantBuy - 0.1;
            double profit = sellAt * keep - cost;
            if (profit <= 0) continue;
            if (c.purseFilterEnabled && SkyProfit.scoreboard != null && SkyProfit.scoreboard.currentPurse > 0
                    && cost > SkyProfit.scoreboard.currentPurse) continue;
            CraftFlip cf = new CraftFlip();
            cf.inputId = rec[0];
            cf.outputId = rec[1];
            cf.name = prettyName(rec[1]);
            cf.ratio = ratio;
            cf.cost = cost;
            cf.sellAt = sellAt;
            cf.profit = profit;
            cf.pct = profit / cost * 100.0;
            out.add(cf);
        }
        Collections.sort(out, new Comparator<CraftFlip>() {
            public int compare(CraftFlip a, CraftFlip b) {
                return Double.compare(b.profit, a.profit);
            }
        });
        return out;
    }

    private List<NpcFlip> computeNpcFlips(Map<String, Product> map) {
        List<NpcFlip> out = new ArrayList<NpcFlip>();
        for (Map.Entry<String, Double> en : NPC_PRICES.entrySet()) {
            Product p = map.get(en.getKey());
            if (p == null || p.instantSell <= 0) continue;
            double buyAt = p.instantSell + 0.1;
            double npc = en.getValue();
            double profit = npc - buyAt;
            if (profit <= 0) continue;
            if (SkyProfit.config != null && SkyProfit.config.purseFilterEnabled
                    && SkyProfit.scoreboard != null && SkyProfit.scoreboard.currentPurse > 0
                    && buyAt > SkyProfit.scoreboard.currentPurse) continue;
            NpcFlip nf = new NpcFlip();
            nf.id = en.getKey();
            nf.name = prettyName(en.getKey());
            nf.buyAt = buyAt;
            nf.npcPrice = npc;
            nf.profit = profit;
            nf.pct = profit / buyAt * 100.0;
            out.add(nf);
        }
        Collections.sort(out, new Comparator<NpcFlip>() {
            public int compare(NpcFlip a, NpcFlip b) {
                return Double.compare(b.profit, a.profit);
            }
        });
        return out;
    }

    public static String prettyName(String id) {
        if (SPECIAL_NAMES.containsKey(id)) return SPECIAL_NAMES.get(id);
        StringBuilder sb = new StringBuilder();
        for (String part : id.split("_")) {
            if (part.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(part.charAt(0)));
            sb.append(part.substring(1).toLowerCase(Locale.ROOT));
        }
        return sb.toString();
    }
}
