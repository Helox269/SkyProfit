package com.example.skyprofit;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.item.ItemStack;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Draws the HUD panel for all 8 Fakepixel Pro modes with screen-bounds clamping & clean GL state. */
public class Overlay {
    private static final String S = "\u00a7";
    public static int lastX = 6;
    public static int lastY = 6;
    public static int lastBoxW = 140;
    public static int lastBoxH = 60;

    @SubscribeEvent
    public void onText(RenderGameOverlayEvent.Text e) {
        Config c = SkyProfit.config;
        if (c == null || !c.overlayEnabled) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.gameSettings.showDebugInfo) return;
        if (mc.currentScreen instanceof SkyProfitScreen) return;
        drawPanel(mc, c, false);
    }

    public static void drawPanel(Minecraft mc, Config c, boolean highlightDrag) {
        List<String> lines;
        switch (SkyProfit.mode) {
            case METHODS: lines = methodsLines(c); break;
            case AH:      lines = ahLines(c); break;
            case MINION:  lines = minionLines(c); break;
            case CRAFT:   lines = craftLines(c); break;
            case NPC:     lines = npcLines(c); break;
            case LOOT:    lines = lootLines(c); break;
            case INV:     lines = invLines(mc, c); break;
            default:      lines = bazaarLines(c); break;
        }

        if (c.orderWatcherEnabled && SkyProfit.orderWatcher != null) {
            int undercuts = SkyProfit.orderWatcher.getUndercutCount();
            if (undercuts > 0) {
                lines.add(S + "c! Undercut: " + S + "e" + undercuts + " order" + (undercuts > 1 ? "s" : "") + S + "7 (/bz)");
            }
        }

        if (c.showSessionProfit) {
            if (c.useScoreboardPurse && SkyProfit.scoreboard != null && SkyProfit.scoreboard.hasPurse()) {
                double delta = SkyProfit.scoreboard.getPurseDelta();
                String col = delta >= 0 ? S + "a+" : S + "c";
                lines.add(S + "8Purse: " + col + fmt(delta) + S + "7 (" + fmt(SkyProfit.scoreboard.getPursePerHour()) + "/h)");
            } else if (SkyProfit.tracker != null) {
                double net = SkyProfit.tracker.getNetProfit();
                String col = net >= 0 ? S + "a+" : S + "c";
                lines.add(S + "8Session: " + col + fmt(net) + S + "7 (" + fmt(SkyProfit.tracker.getProfitPerHour()) + "/h)");
            }
        }
        if (SkyProfit.fpScanner != null && SkyProfit.fpScanner.isScanning()) {
            lines.add(S + "bScanner: " + S + "f" + SkyProfit.fpScanner.status);
        }
        if (c.autoTradeEnabled) {
            String loopTag = c.autoLoopEnabled ? S + "e [LOOP]" : "";
            lines.add(S + "dAuto: " + S + "f" + SkyProfit.trader.status + loopTag);
        }

        FontRenderer fr = mc.fontRendererObj;
        int w = 0;
        for (String l : lines) w = Math.max(w, fr.getStringWidth(l));
        int lineH = fr.FONT_HEIGHT + (c.compactMode ? 1 : 2);
        int h = lines.size() * lineH;

        ScaledResolution sr = new ScaledResolution(mc);
        int maxX = Math.max(2, sr.getScaledWidth() - w - 4);
        int maxY = Math.max(2, sr.getScaledHeight() - h - 4);
        int x = Math.max(2, Math.min(c.overlayX, maxX));
        int y = Math.max(2, Math.min(c.overlayY, maxY));

        lastX = x;
        lastY = y;
        lastBoxW = w;
        lastBoxH = h;

        GlStateManager.pushMatrix();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        if (highlightDrag) {
            Gui.drawRect(x - 4, y - 4, x + w + 4, y + h + 2, 0xCCFFAA00);
        }
        Gui.drawRect(x - 3, y - 3, x + w + 3, y + h + 1, 0x99000000);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        for (String l : lines) {
            fr.drawStringWithShadow(l, x, y, 0xFFFFFF);
            y += lineH;
        }
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.popMatrix();
    }

    private static List<String> methodsLines(Config c) {
        List<String> out = new ArrayList<String>();
        BazaarApi api = SkyProfit.bazaar;
        String srcTag = c.dataSource.toUpperCase(Locale.ROOT) + " | " + api.getProducts().size() + " items";
        out.add(S + "6Fakepixel Best Methods " + S + "7[" + srcTag + "]");

        List<BazaarApi.Flip> bz = api.getFlips();
        if (!bz.isEmpty()) {
            BazaarApi.Flip f = bz.get(0);
            String warn = f.isSpike ? S + "c [SPIKE]" : "";
            out.add(S + "e1. BZ Flip: " + S + "f" + f.name + " " + S + "a+" + fmt(f.net)
                    + S + "7 (" + String.format(Locale.ROOT, "%.1f", f.pct) + "%)" + warn);
        } else {
            out.add(S + "e1. BZ Flip: " + S + "7Press G (/sp scan) to scan /bz");
        }

        List<BazaarApi.CraftFlip> cfList = api.getCraftFlips();
        if (!cfList.isEmpty()) {
            BazaarApi.CraftFlip cf = cfList.get(0);
            out.add(S + "e2. Craft: " + S + "f" + cf.name + " " + S + "a+" + fmt(cf.profit)
                    + S + "7 (" + String.format(Locale.ROOT, "%.1f", cf.pct) + "%)");
        } else {
            out.add(S + "e2. Craft: " + S + "7Scan raw + enchanted in /bz");
        }

        List<BazaarApi.NpcFlip> npcList = api.getNpcFlips();
        if (!npcList.isEmpty()) {
            BazaarApi.NpcFlip nf = npcList.get(0);
            out.add(S + "e3. NPC Flip: " + S + "f" + nf.name + " " + S + "a+" + fmt(nf.profit) + "/u");
        } else {
            out.add(S + "e3. NPC Flip: " + S + "7None profitable right now");
        }

        List<AhScanner.AhSnipe> snipes = SkyProfit.ahScanner != null ? SkyProfit.ahScanner.getSnipes() : Collections.<AhScanner.AhSnipe>emptyList();
        if (!snipes.isEmpty()) {
            AhScanner.AhSnipe sn = snipes.get(0);
            out.add(S + "e4. AH Snipe: " + S + "f" + sn.name + " " + S + "a+" + fmt(sn.profit));
        } else {
            out.add(S + "e4. AH Snipe: " + S + "7Browse /ah or run /sp ahscan");
        }

        if (!api.getProducts().isEmpty()) {
            List<MinionCalc.Result> mRes = SkyProfit.minions.compute(api.getProducts(), c);
            if (!mRes.isEmpty()) {
                MinionCalc.Result m = mRes.get(0);
                out.add(S + "e5. Minion: " + S + "f" + m.name + " x" + c.minionCount
                        + " " + S + "a" + fmt(m.coinsPerDay) + "/d");
            }
        }

        if (c.lootTrackerEnabled && SkyProfit.lootTracker != null && SkyProfit.lootTracker.totalCoins > 0) {
            out.add(S + "e6. Farm/Mine: " + S + "a" + fmt(SkyProfit.lootTracker.getCoinsPerHour()) + "/h "
                    + S + "7(+" + fmt(SkyProfit.lootTracker.totalCoins) + ")");
        }
        return out;
    }

    private static List<String> ahLines(Config c) {
        List<String> out = new ArrayList<String>();
        int tracked = SkyProfit.ahScanner != null ? SkyProfit.ahScanner.getTrackedItemCount() : 0;
        out.add(S + "6Fakepixel AH Snipes " + S + "7[" + tracked + " tracked | H=Copy+/ah]");
        List<AhScanner.AhSnipe> list = SkyProfit.ahScanner != null ? SkyProfit.ahScanner.getSnipes() : Collections.<AhScanner.AhSnipe>emptyList();
        int n = Math.min(c.topN, list.size());
        for (int i = 0; i < n; i++) {
            AhScanner.AhSnipe sn = list.get(i);
            String mark = i == SkyProfit.selected ? S + "a> " : S + "e" + (i + 1) + ". ";
            out.add(mark + S + "f" + sn.name + " " + S + "7" + fmt(sn.price)
                    + "->" + fmt(sn.refPrice) + " " + S + "a+" + fmt(sn.profit));
        }
        if (n == 0) out.add(S + "7Browse /ah or run /sp ahscan to find BIN snipes.");
        return out;
    }

    private static List<String> bazaarLines(Config c) {
        List<String> out = new ArrayList<String>();
        BazaarApi api = SkyProfit.bazaar;
        long updated = api.getLastUpdated();
        String age = updated == 0 ? "empty" : ((System.currentTimeMillis() - updated) / 1000) + "s";
        String tag = c.dataSource.equalsIgnoreCase("fakepixel")
                ? "FP " + api.getFakepixelItemCount() + " items"
                : c.dataSource.toUpperCase(Locale.ROOT) + " | " + age;
        String pf = c.purseFilterEnabled ? " | Purse" : "";
        out.add(S + "6Bazaar Flips " + S + "7[" + c.sortBy + " | " + tag + pf + "]");
        if (api.getLastError() != null) out.add(S + "cAPI error: " + api.getLastError());

        List<BazaarApi.Flip> flips = api.getFlips();
        int n = Math.min(c.topN, flips.size());
        for (int i = 0; i < n; i++) {
            BazaarApi.Flip f = flips.get(i);
            String mark = i == SkyProfit.selected ? S + "a> " : S + "e" + (i + 1) + ". ";
            String trendTag = f.trend > 0 ? S + "a\u25b2" : (f.trend < 0 ? S + "c\u25bc" : "");
            String spikeTag = f.isSpike ? S + "c!" : "";
            out.add(mark + S + "f" + f.name + spikeTag + trendTag + " " + S + "7" + fmt(f.buyAt) + "->" + fmt(f.sellAt)
                    + " " + S + "a+" + fmt(f.net) + S + "7 (" + String.format(Locale.ROOT, "%.1f", f.pct) + "%)");
        }
        if (n == 0) {
            if (c.dataSource.equalsIgnoreCase("fakepixel") && api.getFakepixelItemCount() == 0) {
                out.add(S + "ePress G (/sp scan) or open /bz to scan Fakepixel!");
            } else {
                out.add(S + "7No flips match your filters.");
            }
        }
        return out;
    }

    private static List<String> minionLines(Config c) {
        List<String> out = new ArrayList<String>();
        String tags = MinionCalc.getFuelLabel(c.minionFuel)
                + (c.diamondSpreading ? " +DS" : "")
                + (c.corruptSoil ? " +Soil" : "");
        out.add(S + "6Minions " + S + "7(x" + c.minionCount + ", " + tags + ")");
        MinionCalc calc = SkyProfit.minions;
        if (calc.getError() != null) out.add(S + "c" + calc.getError());
        List<MinionCalc.Result> res = calc.compute(SkyProfit.bazaar.getProducts(), c);
        int n = Math.min(c.topN, res.size());
        for (int i = 0; i < n; i++) {
            MinionCalc.Result r = res.get(i);
            String extra = c.showDailyMinionProfit
                    ? S + "7 (" + fmt(r.coinsPerDay) + "/d)"
                    : S + "7 (" + fmt(r.itemsPerHour) + " items/h)";
            out.add(S + "e" + (i + 1) + ". " + S + "f" + r.name + (r.tier > 0 ? " T" + r.tier : "")
                    + " " + S + "a" + fmt(r.coinsPerHour) + "/h" + extra);
        }
        if (n == 0) out.add(S + "7Scan /bz first to price minions.");
        return out;
    }

    private static List<String> craftLines(Config c) {
        List<String> out = new ArrayList<String>();
        out.add(S + "6Craft Flips " + S + "7(H=Open | B=Buy | N=Sell)");
        List<BazaarApi.CraftFlip> list = SkyProfit.bazaar.getCraftFlips();
        int n = Math.min(c.topN, list.size());
        for (int i = 0; i < n; i++) {
            BazaarApi.CraftFlip cf = list.get(i);
            String mark = i == SkyProfit.selected ? S + "a> " : S + "e" + (i + 1) + ". ";
            out.add(mark + S + "f" + cf.name + " " + S + "a+" + fmt(cf.profit)
                    + S + "7 (" + String.format(Locale.ROOT, "%.1f", cf.pct) + "%)");
        }
        if (n == 0) out.add(S + "7No profitable craft flips right now.");
        return out;
    }

    private static List<String> npcLines(Config c) {
        List<String> out = new ArrayList<String>();
        out.add(S + "6NPC Flips " + S + "7(H=Open /bz | B=Buy Order)");
        List<BazaarApi.NpcFlip> list = SkyProfit.bazaar.getNpcFlips();
        int n = Math.min(c.topN, list.size());
        for (int i = 0; i < n; i++) {
            BazaarApi.NpcFlip nf = list.get(i);
            String mark = i == SkyProfit.selected ? S + "a> " : S + "e" + (i + 1) + ". ";
            out.add(mark + S + "f" + nf.name + " " + S + "7" + fmt(nf.buyAt) + "->" + fmt(nf.npcPrice)
                    + " " + S + "a+" + fmt(nf.profit));
        }
        if (n == 0) out.add(S + "7No profitable NPC flips right now.");
        return out;
    }

    private static List<String> lootLines(Config c) {
        List<String> out = new ArrayList<String>();
        LootTracker lt = SkyProfit.lootTracker;
        out.add(S + "6Farm/Mine Loot " + S + "7[" + fmt(lt.getCoinsPerHour()) + "/h]");
        out.add(S + "fTotal: " + S + "a+" + fmt(lt.totalCoins) + S + "7 (" + lt.totalItems + " items)");
        List<LootTracker.LootEntry> top = lt.getTopLoot();
        int n = Math.min(c.topN, top.size());
        for (int i = 0; i < n; i++) {
            LootTracker.LootEntry le = top.get(i);
            out.add(S + "e" + (i + 1) + ". " + S + "f" + le.name + " " + S + "7x" + le.qty + " " + S + "a+" + fmt(le.coins));
        }
        if (n == 0) out.add(S + "7Farm, mine, or grind mobs to track drops.");
        return out;
    }

    private static List<String> invLines(Minecraft mc, Config c) {
        List<String> out = new ArrayList<String>();
        out.add(S + "6Inventory Value " + S + "7(Bazaar / NPC)");
        if (mc.thePlayer == null || mc.thePlayer.inventory == null) {
            out.add(S + "7No player inventory.");
            return out;
        }
        Map<String, Double> bzMap = new HashMap<String, Double>();
        Map<String, Integer> qtyMap = new HashMap<String, Integer>();
        double totalBz = 0;
        double totalNpc = 0;

        ItemStack[] inv = mc.thePlayer.inventory.mainInventory;
        for (int i = 0; i < inv.length; i++) {
            ItemStack st = inv[i];
            if (st == null) continue;
            BazaarApi.Product p = SkyProfit.bazaar.findProduct(st);
            if (p == null) continue;
            int cnt = Math.max(1, st.stackSize);
            double bz = p.instantSell * cnt;
            double npc = BazaarApi.getNpcPrice(p.id) * cnt;
            totalBz += bz;
            totalNpc += npc;
            Double prev = bzMap.get(p.id);
            bzMap.put(p.id, (prev == null ? 0.0 : prev) + bz);
            Integer pq = qtyMap.get(p.id);
            qtyMap.put(p.id, (pq == null ? 0 : pq) + cnt);
        }

        out.add(S + "fTotal BZ: " + S + "a" + fmt(totalBz) + S + "7 | NPC: " + S + "b" + fmt(totalNpc));
        List<Map.Entry<String, Double>> entries = new ArrayList<Map.Entry<String, Double>>(bzMap.entrySet());
        Collections.sort(entries, new Comparator<Map.Entry<String, Double>>() {
            public int compare(Map.Entry<String, Double> a, Map.Entry<String, Double> b) {
                return Double.compare(b.getValue(), a.getValue());
            }
        });
        int limit = Math.min(c.topN, entries.size());
        for (int i = 0; i < limit; i++) {
            Map.Entry<String, Double> en = entries.get(i);
            String name = BazaarApi.prettyName(en.getKey());
            int q = qtyMap.get(en.getKey());
            out.add(S + "e" + (i + 1) + ". " + S + "f" + name + " " + S + "7x" + q + " " + S + "a" + fmt(en.getValue()));
        }
        if (limit == 0) out.add(S + "7No priced items in inventory.");
        return out;
    }

    public static String fmt(double v) {
        if (Math.abs(v) >= 1e9) return String.format(Locale.ROOT, "%.2fB", v / 1e9);
        if (Math.abs(v) >= 1e6) return String.format(Locale.ROOT, "%.2fM", v / 1e6);
        if (Math.abs(v) >= 1e3) return String.format(Locale.ROOT, "%.1fk", v / 1e3);
        return String.format(Locale.ROOT, "%.1f", v);
    }
}
