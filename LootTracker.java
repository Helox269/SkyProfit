package com.example.skyprofit;

import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Real-time Farming / Mining / Slayer loot value & Coins/Hr tracker.
 * Uses net inventory value deltas so Personal Compactor conversions (160x raw -> 1x enchanted)
 * NEVER double-count profit, and ignores chest/Bazaar GUI transfers.
 */
public class LootTracker {
    public static class LootEntry {
        public String id;
        public String name;
        public int qty;
        public double coins;
    }

    private int tickCounter = 0;
    private boolean initialized = false;
    private boolean wasInGui = false;
    private final Map<String, Integer> lastCounts = new HashMap<String, Integer>();
    private final Map<String, LootEntry> gained = new HashMap<String, LootEntry>();

    public volatile double totalCoins = 0;
    public volatile int totalItems = 0;
    public volatile long sessionStart = System.currentTimeMillis();

    public synchronized void reset() {
        gained.clear();
        totalCoins = 0;
        totalItems = 0;
        sessionStart = System.currentTimeMillis();
        initialized = false;
    }

    public double getCoinsPerHour() {
        double hours = (System.currentTimeMillis() - sessionStart) / 3600000.0;
        if (hours < 0.002) return totalCoins;
        return totalCoins / hours;
    }

    public synchronized List<LootEntry> getTopLoot() {
        List<LootEntry> list = new ArrayList<LootEntry>(gained.values());
        Collections.sort(list, new Comparator<LootEntry>() {
            public int compare(LootEntry a, LootEntry b) {
                return Double.compare(b.coins, a.coins);
            }
        });
        return list;
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || mc.theWorld == null) {
            initialized = false;
            lastCounts.clear();
            return;
        }
        Config c = SkyProfit.config;
        if (c == null || !c.lootTrackerEnabled) return;

        if (mc.currentScreen != null) {
            wasInGui = true;
            return;
        }

        if (++tickCounter < 20) return;
        tickCounter = 0;

        Map<String, Integer> current = snapshotInventory(mc);
        if (!initialized || wasInGui) {
            lastCounts.clear();
            lastCounts.putAll(current);
            initialized = true;
            wasInGui = false;
            return;
        }

        Set<String> allIds = new HashSet<String>(current.keySet());
        allIds.addAll(lastCounts.keySet());

        // Compute net coin delta across all changed items so compactor swaps cancel raw losses cleanly
        double netTickCoins = 0;
        Map<String, Integer> positiveDeltas = new HashMap<String, Integer>();
        for (String id : allIds) {
            Integer cObj = current.get(id);
            Integer pObj = lastCounts.get(id);
            int delta = (cObj == null ? 0 : cObj) - (pObj == null ? 0 : pObj);
            if (delta == 0) continue;
            double unitVal = getBestSellUnitValue(id);
            if (unitVal <= 0) continue;
            netTickCoins += delta * unitVal;
            if (delta > 0) {
                positiveDeltas.put(id, delta);
            }
        }

        if (netTickCoins > 0.5 && !positiveDeltas.isEmpty()) {
            double grossPositiveCoins = 0;
            for (Map.Entry<String, Integer> en : positiveDeltas.entrySet()) {
                grossPositiveCoins += en.getValue() * getBestSellUnitValue(en.getKey());
            }
            double scale = grossPositiveCoins > 0 ? Math.min(1.0, netTickCoins / grossPositiveCoins) : 1.0;

            synchronized (this) {
                for (Map.Entry<String, Integer> en : positiveDeltas.entrySet()) {
                    String id = en.getKey();
                    int dQty = en.getValue();
                    double shareCoins = dQty * getBestSellUnitValue(id) * scale;
                    LootEntry le = gained.get(id);
                    if (le == null) {
                        le = new LootEntry();
                        le.id = id;
                        le.name = BazaarApi.prettyName(id);
                        gained.put(id, le);
                    }
                    le.qty += dQty;
                    le.coins += shareCoins;
                    totalItems += dQty;
                }
                totalCoins += netTickCoins;
            }
        }

        lastCounts.clear();
        lastCounts.putAll(current);
    }

    private static Map<String, Integer> snapshotInventory(Minecraft mc) {
        Map<String, Integer> map = new HashMap<String, Integer>();
        if (mc.thePlayer == null || mc.thePlayer.inventory == null) return map;
        ItemStack[] inv = mc.thePlayer.inventory.mainInventory;
        for (int i = 0; i < inv.length; i++) {
            ItemStack st = inv[i];
            if (st == null) continue;
            BazaarApi.Product p = SkyProfit.bazaar.findProduct(st);
            String id = p != null ? p.id : FakepixelScanner.readSkyBlockId(st);
            if (id == null || id.isEmpty()) continue;
            int cnt = Math.max(1, st.stackSize);
            Integer prev = map.get(id);
            map.put(id, (prev == null ? 0 : prev) + cnt);
        }
        return map;
    }

    private static double getBestSellUnitValue(String id) {
        double npc = BazaarApi.getNpcPrice(id);
        BazaarApi.Product p = SkyProfit.bazaar.getProduct(id);
        double bz = p != null ? p.instantSell : 0;
        return Math.max(bz, npc);
    }
}
