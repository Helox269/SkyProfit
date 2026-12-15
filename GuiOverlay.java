package com.example.skyprofit;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StringUtils;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * O(1) NBT/Fakepixel tooltip pricing (Bazaar + NPC + Fakepixel AH LBIN) with Flip Margin,
 * Trend & Spike badge, plus mode-aware chest GUI side-panel with Max Affordable Profit.
 */
public class GuiOverlay {
    private static final String S = "\u00a7";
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

    public static boolean isGuiReflectionOk() {
        return GUI_LEFT_FIELD != null && GUI_TOP_FIELD != null;
    }

    @SubscribeEvent
    public void onTooltip(ItemTooltipEvent e) {
        Config c = SkyProfit.config;
        if (c == null || !c.tooltipPricesEnabled || e.itemStack == null || e.toolTip == null) return;

        int stack = Math.max(1, e.itemStack.stackSize);
        BazaarApi.Product p = SkyProfit.bazaar.findProduct(e.itemStack);
        if (p != null) {
            double npc = BazaarApi.getNpcPrice(p.id);
            String src = p.scrapedAt > 0 ? "Fakepixel" : "API";
            int trend = SkyProfit.bazaar.getTrendDirection(p);
            String trendStr = trend > 0 ? S + "a \u25b2" : (trend < 0 ? S + "c \u25bc" : "");
            String spikeStr = SkyProfit.bazaar.isPriceSpike(p, c) ? S + "c [SPIKE?]" : "";

            e.toolTip.add("");
            e.toolTip.add(S + "6[SkyProfit - " + src + "]" + trendStr + spikeStr);
            e.toolTip.add(S + "7Bazaar Buy: " + S + "a" + Overlay.fmt(p.instantBuy)
                    + (stack > 1 ? S + "8 (" + Overlay.fmt(p.instantBuy * stack) + ")" : ""));
            e.toolTip.add(S + "7Bazaar Sell: " + S + "e" + Overlay.fmt(p.instantSell)
                    + (stack > 1 ? S + "8 (" + Overlay.fmt(p.instantSell * stack) + ")" : ""));

            if (c.tooltipFlipStats && p.instantBuy > 0 && p.instantSell > 0) {
                double buyAt = p.instantSell + 0.1;
                double sellAt = p.instantBuy - 0.1;
                double net = sellAt * (1.0 - c.taxPercent / 100.0) - buyAt;
                if (net > 0) {
                    double pct = net / buyAt * 100.0;
                    e.toolTip.add(S + "7Flip Net: " + S + "a+" + Overlay.fmt(net)
                            + S + "7 (" + String.format(Locale.ROOT, "%.1f", pct) + "%) | 64x: "
                            + S + "a+" + Overlay.fmt(net * 64));
                }
            }

            if (npc > 0) {
                String best = npc > p.instantSell ? S + "b [SELL NPC!]" : "";
                e.toolTip.add(S + "7NPC Sell: " + S + "b" + Overlay.fmt(npc)
                        + (stack > 1 ? S + "8 (" + Overlay.fmt(npc * stack) + ")" : "") + best);
            }
            return;
        }

        // Non-Bazaar item: show cached Fakepixel AH Lowest BIN & 2nd Lowest BIN
        if (SkyProfit.ahScanner != null) {
            AhScanner.AhRecord rec = SkyProfit.ahScanner.findRecord(e.itemStack);
            if (rec != null && rec.lowestBin > 0) {
                e.toolTip.add("");
                e.toolTip.add(S + "6[SkyProfit - Fakepixel AH]");
                e.toolTip.add(S + "7Lowest BIN: " + S + "a" + Overlay.fmt(rec.lowestBin * stack)
                        + (stack > 1 ? S + "8 (" + Overlay.fmt(rec.lowestBin) + "/u)" : ""));
                if (rec.secondBin > rec.lowestBin) {
                    e.toolTip.add(S + "72nd BIN: " + S + "e" + Overlay.fmt(rec.secondBin * stack));
                }
            }
        }
    }

    private static boolean isSystemMenuTitle(String titleLow) {
        return titleLow.contains("bazaar") || titleLow.contains("auction")
                || titleLow.contains("ultrasequencer") || titleLow.contains("chronomatron")
                || titleLow.contains("superpairs") || titleLow.contains("manage orders")
                || titleLow.contains("\u279c") || titleLow.contains("->");
    }

    @SubscribeEvent
    public void onGuiDraw(GuiScreenEvent.DrawScreenEvent.Post e) {
        Config c = SkyProfit.config;
        if (c == null || !c.chestPanelEnabled) return;
        if (!(e.gui instanceof GuiChest)) return;

        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null) return;
        GuiChest chest = (GuiChest) e.gui;
        List<String> lines = new ArrayList<String>();

        if (SkyProfit.mode == SkyProfit.Mode.CRAFT) {
            BazaarApi.CraftFlip cf = SkyProfit.getSelectedCraftFlip();
            if (cf != null) {
                lines.add(S + "6SkyProfit Craft Inspector");
                lines.add(S + "fOutput: " + S + "e" + cf.name);
                lines.add(S + "7Input: " + S + "f" + cf.ratio + "x " + BazaarApi.prettyName(cf.inputId));
                lines.add(S + "7Cost: " + S + "c" + Overlay.fmt(cf.cost));
                lines.add(S + "7Sell: " + S + "b" + Overlay.fmt(cf.sellAt));
                lines.add(S + "7Profit: " + S + "a+" + Overlay.fmt(cf.profit)
                        + S + "7 (" + String.format(Locale.ROOT, "%.1f", cf.pct) + "%)");
            }
        } else if (SkyProfit.mode == SkyProfit.Mode.NPC) {
            BazaarApi.NpcFlip nf = SkyProfit.getSelectedNpcFlip();
            if (nf != null) {
                lines.add(S + "6SkyProfit NPC Inspector");
                lines.add(S + "fItem: " + S + "e" + nf.name);
                lines.add(S + "7Buy Order: " + S + "a" + Overlay.fmt(nf.buyAt));
                lines.add(S + "7NPC Sell: " + S + "b" + Overlay.fmt(nf.npcPrice));
                lines.add(S + "7Profit/1: " + S + "a+" + Overlay.fmt(nf.profit));
                lines.add(S + "7Profit/64: " + S + "a+" + Overlay.fmt(nf.profit * 64));
            }
        } else if (SkyProfit.mode == SkyProfit.Mode.AH) {
            AhScanner.AhSnipe sn = SkyProfit.getSelectedAhSnipe();
            if (sn != null) {
                lines.add(S + "6SkyProfit AH Inspector");
                lines.add(S + "fItem: " + S + "e" + sn.name);
                lines.add(S + "7BIN Price: " + S + "a" + Overlay.fmt(sn.price));
                lines.add(S + "7Ref Price: " + S + "b" + Overlay.fmt(sn.refPrice));
                lines.add(S + "7Net Profit: " + S + "a+" + Overlay.fmt(sn.profit)
                        + S + "7 (-" + String.format(Locale.ROOT, "%.0f", sn.discountPct) + "%)");
            }
        } else {
            BazaarApi.Flip f = SkyProfit.getSelectedBazaarFlip();
            if (f != null) {
                lines.add(S + "6SkyProfit Flip Inspector");
                lines.add(S + "fTarget: " + S + "e" + f.name + (f.isSpike ? S + "c [SPIKE]" : ""));
                lines.add(S + "7Buy Order: " + S + "a" + Overlay.fmt(f.buyAt));
                lines.add(S + "7Sell Offer: " + S + "b" + Overlay.fmt(f.sellAt));
                lines.add(S + "7Net/item: " + S + "a+" + Overlay.fmt(f.net)
                        + S + "7 (" + String.format(Locale.ROOT, "%.1f", f.pct) + "%)");
                lines.add(S + "8--- Bulk Est. Profit ---");
                lines.add(S + "764x: " + S + "a+" + Overlay.fmt(f.net * 64));
                lines.add(S + "7160x: " + S + "a+" + Overlay.fmt(f.net * 160));
                lines.add(S + "71024x: " + S + "a+" + Overlay.fmt(f.net * 1024));
                if (SkyProfit.scoreboard != null && SkyProfit.scoreboard.currentPurse > 0 && f.buyAt > 0) {
                    long maxAff = Math.min(71680L, (long) Math.floor(SkyProfit.scoreboard.currentPurse / f.buyAt));
                    if (maxAff > 0) {
                        lines.add(S + "7Purse (" + maxAff + "x): " + S + "a+" + Overlay.fmt(f.net * maxAff));
                    }
                }
            }
        }

        if (chest.inventorySlots instanceof ContainerChest) {
            ContainerChest cc = (ContainerChest) chest.inventorySlots;
            IInventory inv = cc.getLowerChestInventory();
            String titleLow = FakepixelScanner.getContainerTitle(cc).toLowerCase(Locale.ROOT);
            boolean allowSlotHighlight = c.npcSlotHighlightEnabled && !isSystemMenuTitle(titleLow);

            double chestBz = 0;
            double chestNpc = 0;
            int matched = 0;
            int size = inv.getSizeInventory();

            List<Integer> npcBetterSlots = new ArrayList<Integer>();
            for (int i = 0; i < size; i++) {
                ItemStack st = inv.getStackInSlot(i);
                if (st == null) continue;
                BazaarApi.Product p = SkyProfit.bazaar.findProduct(st);
                if (p == null) continue;
                int cnt = Math.max(1, st.stackSize);
                double bz = p.instantSell * cnt;
                double npc = BazaarApi.getNpcPrice(p.id) * cnt;
                chestBz += bz;
                chestNpc += npc;
                matched++;
                if (allowSlotHighlight && npc > 0 && npc > bz * 1.02) {
                    npcBetterSlots.add(i);
                }
            }

            if (!npcBetterSlots.isEmpty()) {
                try {
                    int rows = inv.getSizeInventory() / 9;
                    int guiLeft = GUI_LEFT_FIELD != null ? GUI_LEFT_FIELD.getInt(chest) : (chest.width - 176) / 2;
                    int guiTop = GUI_TOP_FIELD != null ? GUI_TOP_FIELD.getInt(chest) : (chest.height - (114 + rows * 18)) / 2;
                    GlStateManager.pushMatrix();
                    GlStateManager.disableLighting();
                    GlStateManager.disableDepth();
                    GlStateManager.enableBlend();
                    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
                    GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
                    for (Integer idx : npcBetterSlots) {
                        Slot s = cc.getSlot(idx);
                        int sx = guiLeft + s.xDisplayPosition;
                        int sy = guiTop + s.yDisplayPosition;
                        Gui.drawRect(sx, sy, sx + 16, sy + 16, 0x5500D0FF);
                    }
                    GlStateManager.enableDepth();
                    GlStateManager.popMatrix();
                } catch (Exception ignored) { }
            }

            if (c.showChestValue && matched > 0 && !isSystemMenuTitle(titleLow)) {
                if (!lines.isEmpty()) lines.add(S + "8--- Chest Value ---");
                else lines.add(S + "6SkyProfit Chest Value");
                lines.add(S + "7BZ Sell: " + S + "a" + Overlay.fmt(chestBz));
                if (chestNpc > 0) lines.add(S + "7NPC Sell: " + S + "b" + Overlay.fmt(chestNpc));
            }
        }

        if (lines.isEmpty()) return;

        if (c.autoTradeEnabled) {
            lines.add(S + "dStatus: " + S + "f" + SkyProfit.trader.status);
        }
        lines.add(S + "8[F8: Dump GUI Labels]");

        FontRenderer fr = mc.fontRendererObj;
        ScaledResolution sr = new ScaledResolution(mc);

        int w = 0;
        for (String l : lines) w = Math.max(w, fr.getStringWidth(l));
        int lineH = fr.FONT_HEIGHT + 2;
        int h = lines.size() * lineH;

        int x = Math.max(4, sr.getScaledWidth() - w - 8);
        int y = Math.max(6, (sr.getScaledHeight() - h) / 2);

        GlStateManager.pushMatrix();
        GlStateManager.disableLighting();
        GlStateManager.disableDepth();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        Gui.drawRect(x - 4, y - 4, x + w + 4, y + h + 2, 0xB0000000);
        for (String l : lines) {
            fr.drawStringWithShadow(l, x, y, 0xFFFFFF);
            y += lineH;
        }
        GlStateManager.enableDepth();
        GlStateManager.popMatrix();
    }
}
