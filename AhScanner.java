package com.example.skyprofit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.event.ClickEvent;
import net.minecraft.event.HoverEvent;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.StringUtils;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Field;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fakepixel Auction House BIN sniper, green slot highlighter, LBIN tooltip provider,
 * stack-normalized pricing, and exact tiered SkyBlock AH tax calculation.
 */
public class AhScanner {
    private static final long RECORD_TTL_MS = 30L * 60L * 1000L; // 30 minutes
    private static final Pattern BIN_RE = Pattern.compile(
            "(?:buy\\s*it\\s*now|bin\\s*price|starting\\s*bid)\\s*:?\\s*([0-9,]+(?:\\.[0-9]+)?[kmb]?)(?:\\s*coins?)?",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern STACK_SUFFIX_RE = Pattern.compile("(?i)\\s*x(\\d+)$");

    private static final Field GUI_LEFT_FIELD;
    private static final Field GUI_TOP_FIELD;

    static {
        Field fl = null, ft = null;
        try {
            fl = ReflectionHelper.findField(GuiContainer.class, "guiLeft", "field_147003_i");
            ft = ReflectionHelper.findField(GuiContainer.class, "guiTop", "field_147009_r");
        } catch (Exception ignored) { }
        GUI_LEFT_FIELD = fl;
        GUI_TOP_FIELD = ft;
    }

    public static class AhRecord {
        public String name;
        public double lowestBin;
        public double secondBin;
        public int samples;
        public long updatedAt;
    }

    public static class AhSnipe {
        public String name;
        public double price;
        public double refPrice;
        public double profit;
        public double discountPct;
        public long seenAt;
    }

    private final File cacheFile;
    private final Object cacheLock = new Object();
    private final Map<String, AhRecord> records = new ConcurrentHashMap<String, AhRecord>();
    private final List<AhSnipe> snipes = new ArrayList<AhSnipe>();
    private final Set<Integer> highlightedSlots = new HashSet<Integer>();
    private final Set<String> alertedKeys = new HashSet<String>();
    private int lastSampledPageHash = 0;
    private long lastSaveMs = 0;
    private boolean dirty = false;

    // Auto AH pager state
    private boolean autoPaging = false;
    private int pagesLeft = 0;
    private int lastPageWinId = -1;
    private int lastPageHash = 0;
    private long nextPageAt = 0;

    public AhScanner(File configDir) {
        this.cacheFile = new File(configDir, "skyprofit_ah_cache.json");
        loadCache();
    }

    /** Tiered SkyBlock / Fakepixel BIN creation + claim tax. */
    public static double calculateAhTax(double sellPrice) {
        if (sellPrice <= 0) return 0;
        double creationRate;
        if (sellPrice < 10000000.0) creationRate = 0.01;
        else if (sellPrice < 100000000.0) creationRate = 0.02;
        else creationRate = 0.025;
        double claimRate = sellPrice > 1000000.0 ? 0.01 : 0.0;
        return sellPrice * (creationRate + claimRate);
    }

    public AhRecord findRecord(ItemStack stack) {
        if (stack == null || records.isEmpty()) return null;
        String disp = StringUtils.stripControlCodes(stack.getDisplayName()).trim();
        if (disp.isEmpty()) return null;
        String key = normalizeAhKey(disp);
        AhRecord rec = records.get(key);
        if (rec != null && (System.currentTimeMillis() - rec.updatedAt) <= RECORD_TTL_MS * 4L) {
            return rec;
        }
        return null;
    }

    public synchronized List<AhSnipe> getSnipes() {
        return new ArrayList<AhSnipe>(snipes);
    }

    public int getTrackedItemCount() {
        return records.size();
    }

    public boolean isAutoPaging() {
        return autoPaging;
    }

    public void startAutoScan(int pages) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null) return;
        if (SkyProfit.trader != null && SkyProfit.trader.busy()) {
            say("Cannot scan /ah while AutoTrader is running. Press Delete first.");
            return;
        }
        if (SkyProfit.fpScanner != null && SkyProfit.fpScanner.isScanning()) {
            say("Cannot scan /ah while /bz scan is running. Press Delete first.");
            return;
        }
        autoPaging = true;
        pagesLeft = Math.max(1, pages);
        lastPageWinId = -1;
        lastPageHash = 0;
        nextPageAt = System.currentTimeMillis() + 600;
        mc.thePlayer.sendChatMessage("/ah");
        say("Scanning " + pagesLeft + " Fakepixel AH pages (press Delete to stop).");
    }

    public void stopAutoScan(boolean announce) {
        if (!autoPaging) return;
        autoPaging = false;
        lastPageWinId = -1;
        lastPageHash = 0;
        saveCacheNow();
        if (announce) {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc.currentScreen instanceof GuiChest && mc.thePlayer != null) mc.thePlayer.closeScreen();
            say("AH scan complete. Tracked " + records.size() + " unique items, " + snipes.size() + " BIN snipes.");
        }
    }

    public synchronized void clearCache() {
        records.clear();
        snipes.clear();
        alertedKeys.clear();
        highlightedSlots.clear();
        lastSampledPageHash = 0;
        saveCacheNow();
    }

    private void say(String s) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer != null) {
            mc.thePlayer.addChatMessage(new ChatComponentText("\u00a76[SkyProfit AH] \u00a7f" + s));
        }
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || mc.theWorld == null) {
            highlightedSlots.clear();
            lastSampledPageHash = 0;
            if (autoPaging) stopAutoScan(false);
            return;
        }
        Config c = SkyProfit.config;
        if (c == null || !c.ahSniperEnabled) {
            highlightedSlots.clear();
            return;
        }

        if (!(mc.currentScreen instanceof GuiChest)) {
            highlightedSlots.clear();
            lastSampledPageHash = 0;
            if (autoPaging && System.currentTimeMillis() > nextPageAt + 4000) {
                stopAutoScan(true);
            }
            return;
        }

        GuiChest gui = (GuiChest) mc.currentScreen;
        if (!(gui.inventorySlots instanceof ContainerChest)) return;
        ContainerChest cc = (ContainerChest) gui.inventorySlots;
        IInventory lower = cc.getLowerChestInventory();
        String title = FakepixelScanner.getContainerTitle(cc).toLowerCase(Locale.ROOT);

        if (!title.contains("auction")) {
            highlightedSlots.clear();
            lastSampledPageHash = 0;
            return;
        }

        long now = System.currentTimeMillis();
        int currentHash = FakepixelScanner.computeChestHash(cc);
        if (currentHash != lastSampledPageHash) {
            lastSampledPageHash = currentHash;
            scanAuctionPage(mc, cc, c, now);
            if (dirty && now - lastSaveMs > 6000) {
                saveCacheNow();
            }
        }

        if (autoPaging && now >= nextPageAt) {
            if (lastPageWinId != -1 && cc.windowId == lastPageWinId && currentHash == lastPageHash && now < nextPageAt + 1200) {
                return;
            }
            if (pagesLeft <= 0) {
                stopAutoScan(true);
                return;
            }
            int nextSlot = findSlot(cc, "next page");
            if (nextSlot == -1) {
                int browser = findSlot(cc, "auctions browser");
                if (browser == -1) browser = findSlot(cc, "browse auctions");
                if (browser != -1) {
                    lastPageWinId = cc.windowId;
                    lastPageHash = currentHash;
                    mc.playerController.windowClick(cc.windowId, browser, 0, 0, mc.thePlayer);
                    nextPageAt = now + c.scanDelayMs + 200;
                    return;
                }
                stopAutoScan(true);
                return;
            }
            lastPageWinId = cc.windowId;
            lastPageHash = currentHash;
            mc.playerController.windowClick(cc.windowId, nextSlot, 0, 0, mc.thePlayer);
            pagesLeft--;
            nextPageAt = now + c.scanDelayMs + 150;
        }
    }

    private void scanAuctionPage(Minecraft mc, ContainerChest cc, Config c, long now) {
        highlightedSlots.clear();
        IInventory lower = cc.getLowerChestInventory();
        int size = lower.getSizeInventory();

        for (int i = 0; i < size; i++) {
            Slot s = cc.getSlot(i);
            if (!s.getHasStack()) continue;
            ItemStack st = s.getStack();
            String disp = StringUtils.stripControlCodes(st.getDisplayName()).trim();
            if (disp.isEmpty()) continue;

            List<String> lore = FakepixelScanner.readCleanLore(st);
            if (lore.isEmpty()) continue;

            double totalBin = 0;
            boolean isBin = false;
            for (String line : lore) {
                String low = line.toLowerCase(Locale.ROOT);
                if (low.contains("buy it now") || low.contains("bin")) isBin = true;
                Matcher m = BIN_RE.matcher(line);
                if (m.find()) {
                    double v = FakepixelScanner.parseCompactNumber(m.group(1));
                    if (v > 0) { totalBin = v; break; }
                }
            }
            if (!isBin || totalBin <= 0) continue;

            // Normalize per-unit price so 1x vs 64x listings never create false BIN snipes
            int qty = Math.max(1, st.stackSize);
            Matcher sm = STACK_SUFFIX_RE.matcher(disp);
            if (qty == 1 && sm.find()) {
                try { qty = Math.max(1, Integer.parseInt(sm.group(1))); } catch (Exception ignored) { }
            }
            double unitBin = totalBin / qty;

            String key = normalizeAhKey(disp);
            AhRecord rec = records.get(key);
            if (rec == null || (now - rec.updatedAt) > RECORD_TTL_MS) {
                rec = new AhRecord();
                rec.name = disp;
                rec.lowestBin = unitBin;
                rec.secondBin = unitBin;
                rec.samples = 1;
                rec.updatedAt = now;
                records.put(key, rec);
                dirty = true;
                continue;
            }

            if (unitBin < rec.lowestBin) {
                rec.secondBin = rec.lowestBin;
                rec.lowestBin = unitBin;
            } else if (unitBin > rec.lowestBin && (rec.secondBin <= rec.lowestBin || unitBin < rec.secondBin)) {
                rec.secondBin = unitBin;
            }
            rec.samples++;
            rec.updatedAt = now;
            dirty = true;

            double refUnit = rec.secondBin > rec.lowestBin ? rec.secondBin : rec.lowestBin;
            if (rec.samples >= 2 && refUnit > unitBin) {
                double refTotal = refUnit * qty;
                double tax = calculateAhTax(refTotal);
                double profit = refTotal - tax - totalBin;
                double discPct = (refTotal - totalBin) / refTotal * 100.0;
                if (c.purseFilterEnabled && SkyProfit.scoreboard != null
                        && SkyProfit.scoreboard.currentPurse > 0 && totalBin > SkyProfit.scoreboard.currentPurse) {
                    continue;
                }
                if (profit >= c.ahMinProfit && discPct >= c.ahMinDiscountPercent) {
                    highlightedSlots.add(i);
                    recordSnipe(mc, c, disp, totalBin, refTotal, profit, discPct);
                }
            }
        }
    }

    private synchronized void recordSnipe(Minecraft mc, Config c, String name, double price, double ref, double profit, double pct) {
        if (alertedKeys.size() > 500) alertedKeys.clear();
        String alertKey = name + "|" + ((long) price);
        if (alertedKeys.add(alertKey)) {
            AhSnipe sn = new AhSnipe();
            sn.name = name;
            sn.price = price;
            sn.refPrice = ref;
            sn.profit = profit;
            sn.discountPct = pct;
            sn.seenAt = System.currentTimeMillis();
            snipes.add(sn);
            Collections.sort(snipes, new Comparator<AhSnipe>() {
                public int compare(AhSnipe a, AhSnipe b) {
                    return Double.compare(b.profit, a.profit);
                }
            });
            if (snipes.size() > 25) snipes.remove(snipes.size() - 1);

            if (mc.thePlayer != null) {
                ChatComponentText comp = new ChatComponentText("\u00a76[SkyProfit AH] \u00a7aBIN SNIPE! \u00a7e" + name + " \u00a7f@ \u00a7a" + Overlay.fmt(price)
                        + " \u00a77(Ref " + Overlay.fmt(ref) + ", \u00a7a+" + Overlay.fmt(profit)
                        + " / -" + String.format(Locale.ROOT, "%.0f", pct) + "%) \u00a7b[Open /ah]");
                comp.getChatStyle().setChatClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/ah"));
                comp.getChatStyle().setChatHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                        new ChatComponentText("\u00a7aClick to open Auction House")));
                mc.thePlayer.addChatMessage(comp);
            }
            if (c.ahSoundAlert && mc.thePlayer != null) {
                mc.thePlayer.playSound("note.pling", 0.9f, 1.6f);
            }
        }
    }

    @SubscribeEvent
    public void onGuiDraw(GuiScreenEvent.DrawScreenEvent.Post e) {
        Config c = SkyProfit.config;
        if (c == null || !c.ahHighlightEnabled || highlightedSlots.isEmpty()) return;
        if (!(e.gui instanceof GuiChest)) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null) return;

        GuiChest gui = (GuiChest) e.gui;
        if (!(gui.inventorySlots instanceof ContainerChest)) return;
        ContainerChest cc = (ContainerChest) gui.inventorySlots;

        try {
            int rows = cc.getLowerChestInventory().getSizeInventory() / 9;
            int guiLeft = GUI_LEFT_FIELD != null ? GUI_LEFT_FIELD.getInt(gui) : (gui.width - 176) / 2;
            int guiTop = GUI_TOP_FIELD != null ? GUI_TOP_FIELD.getInt(gui) : (gui.height - (114 + rows * 18)) / 2;
            GlStateManager.pushMatrix();
            GlStateManager.disableLighting();
            GlStateManager.disableDepth();
            GlStateManager.enableBlend();
            GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            for (Integer idx : highlightedSlots) {
                if (idx < 0 || idx >= cc.inventorySlots.size()) continue;
                Slot s = cc.getSlot(idx);
                int sx = guiLeft + s.xDisplayPosition;
                int sy = guiTop + s.yDisplayPosition;
                Gui.drawRect(sx, sy, sx + 16, sy + 16, 0x8000FF44);
            }
            GlStateManager.enableDepth();
            GlStateManager.popMatrix();
        } catch (Exception ignored) { }
    }

    public static String normalizeAhKey(String disp) {
        String s = STACK_SUFFIX_RE.matcher(disp).replaceFirst("");
        s = s.replaceAll("[^a-zA-Z0-9 '+-]", "").trim().toLowerCase(Locale.ROOT);
        return s.replaceAll("\\s+", " ");
    }

    private static int findSlot(ContainerChest cc, String needle) {
        String low = needle.toLowerCase(Locale.ROOT);
        int size = cc.getLowerChestInventory().getSizeInventory();
        for (int i = 0; i < size; i++) {
            Slot s = cc.getSlot(i);
            if (!s.getHasStack()) continue;
            String n = StringUtils.stripControlCodes(s.getStack().getDisplayName()).trim().toLowerCase(Locale.ROOT);
            if (n.contains(low)) return i;
        }
        return -1;
    }

    private void loadCache() {
        synchronized (cacheLock) {
            if (!cacheFile.exists()) return;
            Reader r = null;
            try {
                r = new FileReader(cacheFile);
                Type mapType = new TypeToken<Map<String, AhRecord>>() {}.getType();
                Map<String, AhRecord> loaded = new Gson().fromJson(r, mapType);
                if (loaded != null) {
                    for (Map.Entry<String, AhRecord> en : loaded.entrySet()) {
                        if (en.getKey() != null && en.getValue() != null && en.getValue().lowestBin > 0) {
                            records.put(en.getKey(), en.getValue());
                        }
                    }
                }
            } catch (Exception ignored) {
            } finally {
                try { if (r != null) r.close(); } catch (Exception ignored) { }
            }
        }
    }

    private void saveCacheNow() {
        synchronized (cacheLock) {
            File tmp = new File(cacheFile.getParentFile(), cacheFile.getName() + ".tmp");
            Writer w = null;
            try {
                w = new FileWriter(tmp);
                new GsonBuilder().setPrettyPrinting().create().toJson(records, w);
                w.flush();
                w.close();
                w = null;
                if (cacheFile.exists()) cacheFile.delete();
                tmp.renameTo(cacheFile);
                dirty = false;
                lastSaveMs = System.currentTimeMillis();
            } catch (Exception ignored) {
                try { if (w != null) w.close(); } catch (Exception ignored2) { }
            }
        }
    }
}
