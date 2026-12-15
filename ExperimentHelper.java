package com.example.skyprofit;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StringUtils;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Fakepixel QoL utilities:
 *  1. Full Experimentation Table Solver: Ultrasequencer, Chronomatron & Superpairs!
 *  2. Toggleable Anti-AFK pulse (OFF by default, safely releases sneak)
 */
public class ExperimentHelper {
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

    private static class PairTile {
        String key;
        String tag;
        boolean powerup;
    }

    private final Map<Integer, Integer> ultraOrder = new HashMap<Integer, Integer>();
    private final List<Integer> chronoSeq = new ArrayList<Integer>();
    private final Map<Integer, PairTile> superpairs = new HashMap<Integer, PairTile>();
    private int lastGlowingSlot = -1;
    private boolean chronoWasRemembering = false;

    // Anti-AFK state
    private double lastX = 0, lastY = 0, lastZ = 0;
    private long lastMovedAt = System.currentTimeMillis();
    private long lastPulseAt = 0;
    private int sneakTicksLeft = 0;
    private boolean nudgeDir = true;

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || mc.theWorld == null) {
            releaseSneak(mc);
            clearAllExperiments();
            return;
        }

        handleAntiAfk(mc);
        handleExperiments(mc);
    }

    private void clearAllExperiments() {
        ultraOrder.clear();
        chronoSeq.clear();
        superpairs.clear();
        lastGlowingSlot = -1;
        chronoWasRemembering = false;
    }

    private void releaseSneak(Minecraft mc) {
        if (sneakTicksLeft > 0) {
            sneakTicksLeft = 0;
            if (mc != null && mc.gameSettings != null) {
                KeyBinding.setKeyBindState(mc.gameSettings.keyBindSneak.getKeyCode(), false);
            }
        }
    }

    private void handleAntiAfk(Minecraft mc) {
        Config c = SkyProfit.config;
        if (c == null || !c.antiAfkEnabled || mc.currentScreen != null) {
            releaseSneak(mc);
            return;
        }
        if (sneakTicksLeft > 0) {
            sneakTicksLeft--;
            if (sneakTicksLeft == 0) {
                KeyBinding.setKeyBindState(mc.gameSettings.keyBindSneak.getKeyCode(), false);
            }
        }

        long now = System.currentTimeMillis();
        double dx = Math.abs(mc.thePlayer.posX - lastX);
        double dy = Math.abs(mc.thePlayer.posY - lastY);
        double dz = Math.abs(mc.thePlayer.posZ - lastZ);
        if (dx > 0.05 || dy > 0.05 || dz > 0.05) {
            lastX = mc.thePlayer.posX;
            lastY = mc.thePlayer.posY;
            lastZ = mc.thePlayer.posZ;
            lastMovedAt = now;
            return;
        }

        long intervalMs = c.antiAfkIntervalSec * 1000L;
        if (now - lastMovedAt >= intervalMs && now - lastPulseAt >= intervalMs) {
            lastPulseAt = now;
            mc.thePlayer.rotationYaw += nudgeDir ? 0.6f : -0.6f;
            nudgeDir = !nudgeDir;
            KeyBinding.setKeyBindState(mc.gameSettings.keyBindSneak.getKeyCode(), true);
            sneakTicksLeft = 4;
        }
    }

    private void handleExperiments(Minecraft mc) {
        Config c = SkyProfit.config;
        if (c == null || !c.experimentSolverEnabled) {
            clearAllExperiments();
            return;
        }

        if (!(mc.currentScreen instanceof GuiChest)) {
            clearAllExperiments();
            return;
        }

        GuiChest gui = (GuiChest) mc.currentScreen;
        if (!(gui.inventorySlots instanceof ContainerChest)) return;
        ContainerChest cc = (ContainerChest) gui.inventorySlots;
        IInventory lower = cc.getLowerChestInventory();
        String title = FakepixelScanner.getContainerTitle(cc).toLowerCase(Locale.ROOT);
        Item glassPaneItem = Item.getItemFromBlock(Blocks.stained_glass_pane);
        Item glassBlockItem = Item.getItemFromBlock(Blocks.stained_glass);
        Item glowstoneItem = Item.getItemFromBlock(Blocks.glowstone);

        if (title.contains("ultrasequencer")) {
            chronoSeq.clear();
            superpairs.clear();
            ItemStack statusItem = lower.getSizeInventory() > 49 ? lower.getStackInSlot(49) : null;
            String statusName = statusItem != null ? StringUtils.stripControlCodes(statusItem.getDisplayName()).toLowerCase(Locale.ROOT) : "";
            if (statusName.contains("remember")) {
                ultraOrder.clear();
                for (int i = 9; i < 45 && i < lower.getSizeInventory(); i++) {
                    ItemStack st = lower.getStackInSlot(i);
                    if (st == null || st.getItem() == glassPaneItem) continue;
                    String dn = StringUtils.stripControlCodes(st.getDisplayName()).trim();
                    if (dn.matches("\\d+")) {
                        try {
                            ultraOrder.put(i, Integer.parseInt(dn));
                        } catch (Exception ignored) { }
                    } else if (!dn.isEmpty() && st.stackSize >= 1 && st.stackSize <= 20) {
                        ultraOrder.put(i, st.stackSize);
                    }
                }
            }
        } else if (title.contains("chronomatron")) {
            ultraOrder.clear();
            superpairs.clear();
            ItemStack statusItem = lower.getSizeInventory() > 49 ? lower.getStackInSlot(49) : null;
            String statusName = statusItem != null ? StringUtils.stripControlCodes(statusItem.getDisplayName()).toLowerCase(Locale.ROOT) : "";
            boolean remembering = statusName.contains("remember");
            if (remembering) {
                if (!chronoWasRemembering) {
                    chronoSeq.clear();
                    lastGlowingSlot = -1;
                    chronoWasRemembering = true;
                }
                int glowing = -1;
                for (int i = 9; i < 45 && i < lower.getSizeInventory(); i++) {
                    ItemStack st = lower.getStackInSlot(i);
                    if (st != null && st.getItem() != glassPaneItem && (st.isItemEnchanted() || st.getItem() == glowstoneItem)) {
                        glowing = i;
                        break;
                    }
                }
                if (glowing != -1 && glowing != lastGlowingSlot) {
                    chronoSeq.add(glowing);
                    lastGlowingSlot = glowing;
                } else if (glowing == -1) {
                    lastGlowingSlot = -1;
                }
            } else {
                chronoWasRemembering = false;
                lastGlowingSlot = -1;
            }
        } else if (title.contains("superpairs")) {
            ultraOrder.clear();
            chronoSeq.clear();
            int size = Math.min(45, lower.getSizeInventory());
            for (int i = 9; i < size; i++) {
                ItemStack st = lower.getStackInSlot(i);
                if (st == null) {
                    superpairs.remove(i);
                    continue;
                }
                Item item = st.getItem();
                if (item == glassPaneItem) {
                    String pn = StringUtils.stripControlCodes(st.getDisplayName()).trim().toLowerCase(Locale.ROOT);
                    if (pn.isEmpty() || pn.contains("found") || pn.contains("matched") || pn.contains("claimed")) {
                        superpairs.remove(i);
                    }
                    continue;
                }
                if (item == glassBlockItem) continue;
                String dn = StringUtils.stripControlCodes(st.getDisplayName()).trim();
                String low = dn.toLowerCase(Locale.ROOT);
                if (dn.isEmpty() || low.contains("click any") || low.contains("click a second")
                        || low.contains("next click") || low.equals("?") || low.contains("remaining")) {
                    continue;
                }
                String key = Item.getIdFromItem(item) + ":" + st.getMetadata() + ":" + low;
                PairTile pt = new PairTile();
                pt.key = key;
                pt.powerup = low.contains("instant find") || low.contains("gained") || low.contains("+") || low.contains("powerup");
                pt.tag = shortTag(dn);
                superpairs.put(i, pt);
            }
        } else {
            clearAllExperiments();
        }
    }

    private static String shortTag(String dn) {
        String clean = dn.replaceAll("[^a-zA-Z0-9 ]", "").trim();
        if (clean.isEmpty()) return "?";
        String[] parts = clean.split("\\s+");
        if (parts.length >= 2) {
            return ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase(Locale.ROOT);
        }
        return clean.length() >= 2 ? clean.substring(0, 2).toUpperCase(Locale.ROOT) : clean.toUpperCase(Locale.ROOT);
    }

    @SubscribeEvent
    public void onGuiDraw(GuiScreenEvent.DrawScreenEvent.Post e) {
        Config c = SkyProfit.config;
        if (c == null || !c.experimentSolverEnabled) return;
        if (!(e.gui instanceof GuiChest)) return;
        if (ultraOrder.isEmpty() && chronoSeq.isEmpty() && superpairs.isEmpty()) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null) return;

        GuiChest gui = (GuiChest) e.gui;
        if (!(gui.inventorySlots instanceof ContainerChest)) return;
        ContainerChest cc = (ContainerChest) gui.inventorySlots;
        FontRenderer fr = mc.fontRendererObj;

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

            if (!ultraOrder.isEmpty()) {
                for (Map.Entry<Integer, Integer> en : ultraOrder.entrySet()) {
                    int idx = en.getKey();
                    if (idx < 0 || idx >= cc.inventorySlots.size()) continue;
                    Slot s = cc.getSlot(idx);
                    int sx = guiLeft + s.xDisplayPosition;
                    int sy = guiTop + s.yDisplayPosition;
                    Gui.drawRect(sx, sy, sx + 16, sy + 16, 0x60FFAA00);
                    fr.drawStringWithShadow(String.valueOf(en.getValue()), sx + 4, sy + 4, 0xFFFF55);
                }
            }

            if (!chronoSeq.isEmpty()) {
                Map<Integer, StringBuilder> grouped = new LinkedHashMap<Integer, StringBuilder>();
                for (int step = 0; step < chronoSeq.size(); step++) {
                    int idx = chronoSeq.get(step);
                    StringBuilder sb = grouped.get(idx);
                    if (sb == null) {
                        sb = new StringBuilder();
                        grouped.put(idx, sb);
                    } else {
                        sb.append(',');
                    }
                    sb.append(step + 1);
                }
                for (Map.Entry<Integer, StringBuilder> en : grouped.entrySet()) {
                    int idx = en.getKey();
                    if (idx < 0 || idx >= cc.inventorySlots.size()) continue;
                    Slot s = cc.getSlot(idx);
                    int sx = guiLeft + s.xDisplayPosition;
                    int sy = guiTop + s.yDisplayPosition;
                    Gui.drawRect(sx, sy, sx + 16, sy + 16, 0x6000FF55);
                    String lbl = en.getValue().toString();
                    int tx = sx + Math.max(1, (16 - fr.getStringWidth(lbl)) / 2);
                    fr.drawStringWithShadow(lbl, tx, sy + 4, 0x55FF55);
                }
            }

            if (!superpairs.isEmpty()) {
                // Count occurrences per item key to detect discovered pairs
                Map<String, List<Integer>> byKey = new LinkedHashMap<String, List<Integer>>();
                for (Map.Entry<Integer, PairTile> en : superpairs.entrySet()) {
                    List<Integer> slots = byKey.get(en.getValue().key);
                    if (slots == null) {
                        slots = new ArrayList<Integer>();
                        byKey.put(en.getValue().key, slots);
                    }
                    slots.add(en.getKey());
                }

                int pairId = 1;
                for (Map.Entry<String, List<Integer>> grp : byKey.entrySet()) {
                    List<Integer> slots = grp.getValue();
                    boolean matched = slots.size() >= 2;
                    int assignedId = matched ? pairId++ : 0;

                    for (Integer idx : slots) {
                        if (idx < 0 || idx >= cc.inventorySlots.size()) continue;
                        Slot s = cc.getSlot(idx);
                        int sx = guiLeft + s.xDisplayPosition;
                        int sy = guiTop + s.yDisplayPosition;
                        PairTile pt = superpairs.get(idx);

                        if (pt.powerup) {
                            Gui.drawRect(sx, sy, sx + 16, sy + 16, 0x75FFAA00);
                            fr.drawStringWithShadow("\u2605", sx + 4, sy + 4, 0xFFFF55);
                        } else if (matched) {
                            Gui.drawRect(sx, sy, sx + 16, sy + 16, 0x7500FF55);
                            String lbl = "P" + assignedId;
                            int tx = sx + Math.max(1, (16 - fr.getStringWidth(lbl)) / 2);
                            fr.drawStringWithShadow(lbl, tx, sy + 4, 0xFFFFFF);
                        } else {
                            Gui.drawRect(sx, sy, sx + 16, sy + 16, 0x4500AAFF);
                            int tx = sx + Math.max(1, (16 - fr.getStringWidth(pt.tag)) / 2);
                            fr.drawStringWithShadow(pt.tag, tx, sy + 4, 0xCCEEFF);
                        }
                    }
                }
            }

            GlStateManager.enableDepth();
            GlStateManager.popMatrix();
        } catch (Exception ignored) { }
    }
}
