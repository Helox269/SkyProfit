package com.example.skyprofit;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.StringUtils;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Live in-game Fakepixel Bazaar lore scraper + content-hash-aware auto-category scanner + GUI dumper.
 */
public class FakepixelScanner {
    private static final Pattern BUY_PRICE_RE = Pattern.compile(
            "(?:buy\\s*(?:price|instantly)|instant\\s*buy)\\s*:?\\s*([0-9,]+(?:\\.[0-9]+)?[kmb]?)(?:\\s*coins?)?",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern SELL_PRICE_RE = Pattern.compile(
            "(?:sell\\s*(?:price|instantly)|instant\\s*sell)\\s*:?\\s*([0-9,]+(?:\\.[0-9]+)?[kmb]?)(?:\\s*coins?)?",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern UNIT_PRICE_RE = Pattern.compile(
            "(?:price\\s*per\\s*unit|unit\\s*price|top\\s*order|best\\s*offer|buy\\s*price|sell\\s*price)\\s*:?\\s*([0-9,]+(?:\\.[0-9]+)?[kmb]?)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern COINS_ANY_RE = Pattern.compile(
            "([0-9,]+(?:\\.[0-9]+)?[kmb]?)\\s*coins?",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern VOL_RE = Pattern.compile(
            "([0-9,]+(?:\\.[0-9]+)?[kmb]?)\\s*(?:in\\s*7d|instabuys|instasells|traded|volume)",
            Pattern.CASE_INSENSITIVE
    );

    private static final String[] CATEGORIES = {
            "Farming", "Mining", "Combat", "Woods & Fishes", "Oddities"
    };

    private final File dumpFile;
    private long lastPassiveScanMs = 0;

    // Auto-scanner state
    private boolean scanning = false;
    private int catIdx = 0;
    private final Deque<Integer> subSlots = new ArrayDeque<Integer>();
    private boolean waitingCategoryLoad = false;
    private boolean waitingSubPage = false;
    private boolean waitingReturn = false;
    private int lastWinId = -1;
    private int lastChestHash = 0;
    private long nextStepAt = 0;
    private int scrapedThisRun = 0;
    public volatile String status = "idle";

    public FakepixelScanner(File configDir) {
        this.dumpFile = new File(configDir, "skyprofit_gui_dump.txt");
    }

    public boolean isScanning() {
        return scanning;
    }

    public static String getContainerTitle(ContainerChest cc) {
        if (cc == null) return "";
        IInventory lower = cc.getLowerChestInventory();
        if (lower == null || lower.getDisplayName() == null) return "";
        String raw = lower.getDisplayName().getUnformattedText();
        return raw != null ? StringUtils.stripControlCodes(raw).trim() : "";
    }

    public static int computeChestHash(ContainerChest cc) {
        IInventory lower = cc.getLowerChestInventory();
        String title = (lower != null && lower.getDisplayName() != null)
                ? lower.getDisplayName().getUnformattedText() : "";
        int h = title.hashCode();
        if (lower == null) return h;
        int size = lower.getSizeInventory();
        for (int i = 0; i < size; i++) {
            ItemStack st = lower.getStackInSlot(i);
            if (st != null) {
                h = 31 * h + i;
                h = 31 * h + st.getDisplayName().hashCode();
                h = 31 * h + st.stackSize;
                // Include Lore tag hash so identical item names with different AH/BZ prices never collide
                if (st.hasTagCompound() && st.getTagCompound().hasKey("display", 10)) {
                    NBTTagCompound disp = st.getTagCompound().getCompoundTag("display");
                    if (disp.hasKey("Lore", 9)) {
                        NBTTagList lore = disp.getTagList("Lore", 8);
                        h = 31 * h + lore.tagCount();
                        int lim = Math.min(4, lore.tagCount());
                        for (int j = 0; j < lim; j++) {
                            h = 31 * h + lore.getStringTagAt(j).hashCode();
                        }
                    }
                }
            }
        }
        return h;
    }

    public void startAutoScan() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null) return;
        if (SkyProfit.trader != null && SkyProfit.trader.busy()) {
            say("Cannot scan while AutoTrader is running. Press Delete first.");
            return;
        }
        if (SkyProfit.ahScanner != null && SkyProfit.ahScanner.isAutoPaging()) {
            say("Cannot scan /bz while AH scan is running. Press Delete first.");
            return;
        }
        scanning = true;
        catIdx = 0;
        subSlots.clear();
        waitingCategoryLoad = false;
        waitingSubPage = false;
        waitingReturn = false;
        lastWinId = -1;
        lastChestHash = 0;
        scrapedThisRun = 0;
        status = "scanning /bz";
        mc.thePlayer.sendChatMessage("/bz");
        nextStepAt = System.currentTimeMillis() + Math.max(500, SkyProfit.config.scanDelayMs);
        say("Started Fakepixel Bazaar auto-scan (press Delete to stop).");
    }

    public void stopAutoScan(boolean announce) {
        if (!scanning) return;
        scanning = false;
        subSlots.clear();
        waitingCategoryLoad = false;
        waitingSubPage = false;
        waitingReturn = false;
        status = "idle";
        SkyProfit.bazaar.flushFakepixelUpdates(true);
        if (announce) {
            say("Fakepixel Bazaar scan finished. Captured " + scrapedThisRun
                    + " updates (" + SkyProfit.bazaar.getFakepixelItemCount() + " total items cached).");
        }
    }

    private void say(String s) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer != null) {
            mc.thePlayer.addChatMessage(new ChatComponentText("\u00a76[SkyProfit FP] \u00a7f" + s));
        }
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || mc.theWorld == null) {
            if (scanning) stopAutoScan(false);
            return;
        }

        if (!(mc.currentScreen instanceof GuiChest)) {
            if (scanning && System.currentTimeMillis() > nextStepAt + 4000) {
                stopAutoScan(true);
            }
            return;
        }

        GuiChest gui = (GuiChest) mc.currentScreen;
        if (!(gui.inventorySlots instanceof ContainerChest)) return;
        ContainerChest cc = (ContainerChest) gui.inventorySlots;
        IInventory lower = cc.getLowerChestInventory();
        String title = getContainerTitle(cc);
        String titleLow = title.toLowerCase(Locale.ROOT);

        long now = System.currentTimeMillis();
        if (now - lastPassiveScanMs >= 300) {
            if (titleLow.contains("bazaar") || titleLow.contains("\u279c") || titleLow.contains("->")
                    || titleLow.contains("farming") || titleLow.contains("mining")
                    || titleLow.contains("combat") || titleLow.contains("woods") || titleLow.contains("oddities")) {
                lastPassiveScanMs = now;
                int hits = scrapeChest(cc, title);
                if (hits > 0) {
                    scrapedThisRun += hits;
                    SkyProfit.bazaar.flushFakepixelUpdates(false);
                }
            }
        }

        if (scanning && now >= nextStepAt) {
            stepAutoScan(mc, cc, title);
        }
    }

    private boolean hasGuiChanged(ContainerChest cc) {
        return cc.windowId != lastWinId || computeChestHash(cc) != lastChestHash;
    }

    private void stepAutoScan(Minecraft mc, ContainerChest cc, String title) {
        long now = System.currentTimeMillis();
        int delay = SkyProfit.config.scanDelayMs;

        // Wait for clicked category to load (supports in-place slot updates without windowId change)
        if (waitingCategoryLoad) {
            if (!hasGuiChanged(cc) && now < nextStepAt + 900) return;
            waitingCategoryLoad = false;
            scrapedThisRun += scrapeChest(cc, title);
            queueSubGroupSlots(cc);
            nextStepAt = now + 150;
            return;
        }

        // Scrape opened product sub-page and click Go Back
        if (waitingSubPage) {
            if (!hasGuiChanged(cc) && now < nextStepAt + 900) return;
            scrapedThisRun += scrapeChest(cc, title);
            SkyProfit.bazaar.flushFakepixelUpdates(false);
            waitingSubPage = false;

            int backSlot = findBackSlot(cc);
            if (backSlot != -1) {
                lastWinId = cc.windowId;
                lastChestHash = computeChestHash(cc);
                mc.playerController.windowClick(cc.windowId, backSlot, 0, 0, mc.thePlayer);
                waitingReturn = true;
                nextStepAt = now + delay;
                return;
            }
        }

        if (waitingReturn) {
            if (!hasGuiChanged(cc) && now < nextStepAt + 900) return;
            waitingReturn = false;
        }

        // Click next sub-group inside current category
        if (!subSlots.isEmpty()) {
            int slotIdx = subSlots.poll();
            if (slotIdx >= 0 && slotIdx < cc.getLowerChestInventory().getSizeInventory()) {
                Slot s = cc.getSlot(slotIdx);
                if (s.getHasStack()) {
                    lastWinId = cc.windowId;
                    lastChestHash = computeChestHash(cc);
                    mc.playerController.windowClick(cc.windowId, slotIdx, 0, 0, mc.thePlayer);
                    waitingSubPage = true;
                    nextStepAt = now + delay;
                    return;
                }
            }
        }

        // Advance to next Bazaar category
        if (catIdx >= CATEGORIES.length) {
            if (mc.thePlayer != null) mc.thePlayer.closeScreen();
            stopAutoScan(true);
            return;
        }

        String targetCat = CATEGORIES[catIdx++];
        int catSlot = findCategorySlot(cc, targetCat);
        status = "scan: " + targetCat;
        // If this category is already open on /bz entry (e.g. Farming), scan sub-groups right away
        if (title != null && title.toLowerCase(Locale.ROOT).contains(targetCat.toLowerCase(Locale.ROOT))) {
            scrapedThisRun += scrapeChest(cc, title);
            queueSubGroupSlots(cc);
            nextStepAt = now + 150;
            return;
        }
        if (catSlot != -1) {
            lastWinId = cc.windowId;
            lastChestHash = computeChestHash(cc);
            mc.playerController.windowClick(cc.windowId, catSlot, 0, 0, mc.thePlayer);
            waitingCategoryLoad = true;
            nextStepAt = now + delay;
        } else {
            nextStepAt = now + 200;
        }
    }

    private void queueSubGroupSlots(ContainerChest cc) {
        subSlots.clear();
        IInventory lower = cc.getLowerChestInventory();
        int size = lower.getSizeInventory();
        for (int i = 0; i < size; i++) {
            int col = i % 9;
            int row = i / 9;
            if (col < 2 || col > 7 || row < 1 || row > 4) continue;
            Slot s = cc.getSlot(i);
            if (!s.getHasStack()) continue;
            List<String> lore = readCleanLore(s.getStack());
            for (String line : lore) {
                String l = line.toLowerCase(Locale.ROOT);
                if (l.contains("click to view") || l.contains("products")) {
                    subSlots.add(i);
                    break;
                }
            }
        }
    }

    private int scrapeChest(ContainerChest cc, String title) {
        IInventory lower = cc.getLowerChestInventory();
        int size = lower.getSizeInventory();
        int updated = 0;

        double pageBuy = 0;
        double pageSell = 0;
        String pageItemName = extractProductNameFromTitle(title);
        String pageItemNbtId = null;
        if (size > 13 && lower.getStackInSlot(13) != null) {
            ItemStack center = lower.getStackInSlot(13);
            String cName = StringUtils.stripControlCodes(center.getDisplayName()).trim();
            String cLow = cName.toLowerCase(Locale.ROOT);
            if (!cName.isEmpty() && !cLow.contains("buy") && !cLow.contains("sell") && !cLow.contains("manage") && !cLow.contains("go back")) {
                if (pageItemName == null) pageItemName = cName;
                pageItemNbtId = readSkyBlockId(center);
            }
        }

        for (int i = 0; i < size; i++) {
            Slot s = cc.getSlot(i);
            if (!s.getHasStack()) continue;
            ItemStack st = s.getStack();
            String disp = StringUtils.stripControlCodes(st.getDisplayName()).trim();
            if (disp.isEmpty()) continue;
            String dispLow = disp.toLowerCase(Locale.ROOT);

            if (dispLow.equals("close") || dispLow.equals("go back") || dispLow.contains("manage orders")
                    || dispLow.contains("search") || dispLow.contains("bazaar") || dispLow.contains("sell inventory")) {
                continue;
            }

            List<String> lore = readCleanLore(st);
            if (lore.isEmpty()) continue;

            if (dispLow.contains("buy instantly") || dispLow.equals("buy order") || dispLow.contains("create buy order")) {
                double u = parsePriceFallback(lore);
                if (u > 0 && dispLow.contains("buy instantly")) pageBuy = u;
                else if (u > 0 && pageSell <= 0) pageSell = u;
                continue;
            }
            if (dispLow.contains("sell instantly") || dispLow.equals("sell offer") || dispLow.contains("create sell offer")) {
                double u = parsePriceFallback(lore);
                if (u > 0 && dispLow.contains("sell instantly")) pageSell = u;
                else if (u > 0 && pageBuy <= 0) pageBuy = u;
                continue;
            }

            double buy = parseFirst(BUY_PRICE_RE, lore);
            double sell = parseFirst(SELL_PRICE_RE, lore);
            if (buy <= 0 && sell <= 0) continue;

            double vol = parseFirst(VOL_RE, lore);
            String nbtId = readSkyBlockId(st);
            if (SkyProfit.bazaar.recordFakepixelPrice(disp, nbtId, buy, sell, vol)) {
                updated++;
            }
        }

        if (pageItemName != null && (pageBuy > 0 || pageSell > 0)) {
            if (SkyProfit.bazaar.recordFakepixelPrice(pageItemName, pageItemNbtId, pageBuy, pageSell, 0)) {
                updated++;
            }
        }
        return updated;
    }

    private static double parsePriceFallback(List<String> lore) {
        double v = parseFirst(UNIT_PRICE_RE, lore);
        if (v > 0) return v;
        return parseFirst(COINS_ANY_RE, lore);
    }

    private static String extractProductNameFromTitle(String title) {
        if (title == null) return null;
        String[] seps = {"\u279c", "->", "\u00bb", " - ", ":"};
        for (String sep : seps) {
            int idx = title.lastIndexOf(sep);
            if (idx != -1) {
                String tail = title.substring(idx + sep.length()).trim();
                if (!tail.isEmpty() && !tail.equalsIgnoreCase("Bazaar")) return tail;
            }
        }
        return null;
    }

    private static int findCategorySlot(ContainerChest cc, String catName) {
        String low = catName.toLowerCase(Locale.ROOT);
        int size = cc.getLowerChestInventory().getSizeInventory();
        // Check left category column (col 0) first so sub-items with similar names never collide
        for (int i = 0; i < size; i += 9) {
            Slot s = cc.getSlot(i);
            if (!s.getHasStack()) continue;
            String n = StringUtils.stripControlCodes(s.getStack().getDisplayName()).trim().toLowerCase(Locale.ROOT);
            if (n.equals(low) || n.contains(low)) return i;
        }
        return findSlotByName(cc, catName);
    }

    private static int findBackSlot(ContainerChest cc) {
        int s = findSlotByName(cc, "go back");
        if (s != -1) return s;
        s = findSlotByName(cc, "back");
        if (s != -1) return s;
        return findSlotByName(cc, "return");
    }

    private static int findSlotByName(ContainerChest cc, String needle) {
        String low = needle.toLowerCase(Locale.ROOT);
        int size = cc.getLowerChestInventory().getSizeInventory();
        for (int i = 0; i < size; i++) {
            Slot s = cc.getSlot(i);
            if (!s.getHasStack()) continue;
            String n = StringUtils.stripControlCodes(s.getStack().getDisplayName()).trim().toLowerCase(Locale.ROOT);
            if (n.equals(low) || n.contains(low)) return i;
        }
        return -1;
    }

    public static List<String> readCleanLore(ItemStack stack) {
        List<String> out = new ArrayList<String>();
        if (stack == null || !stack.hasTagCompound()) return out;
        NBTTagCompound tag = stack.getTagCompound();
        if (!tag.hasKey("display", 10)) return out;
        NBTTagCompound disp = tag.getCompoundTag("display");
        if (!disp.hasKey("Lore", 9)) return out;
        NBTTagList list = disp.getTagList("Lore", 8);
        for (int i = 0; i < list.tagCount(); i++) {
            String s = StringUtils.stripControlCodes(list.getStringTagAt(i)).trim();
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    public static String readSkyBlockId(ItemStack stack) {
        if (stack == null || !stack.hasTagCompound()) return null;
        NBTTagCompound tag = stack.getTagCompound();
        if (tag.hasKey("ExtraAttributes", 10)) {
            NBTTagCompound extra = tag.getCompoundTag("ExtraAttributes");
            if (extra.hasKey("id", 8)) return extra.getString("id");
        }
        return null;
    }

    private static double parseFirst(Pattern p, List<String> lines) {
        for (String line : lines) {
            Matcher m = p.matcher(line);
            if (m.find()) {
                double v = parseCompactNumber(m.group(1));
                if (v > 0) return v;
            }
        }
        return 0;
    }

    public static double parseCompactNumber(String raw) {
        if (raw == null || raw.isEmpty()) return 0;
        String s = raw.replace(",", "").trim().toLowerCase(Locale.ROOT);
        double mult = 1.0;
        if (s.endsWith("k")) { mult = 1e3; s = s.substring(0, s.length() - 1); }
        else if (s.endsWith("m")) { mult = 1e6; s = s.substring(0, s.length() - 1); }
        else if (s.endsWith("b")) { mult = 1e9; s = s.substring(0, s.length() - 1); }
        try {
            return Double.parseDouble(s) * mult;
        } catch (Exception e) {
            return 0;
        }
    }

    /** Dumps currently open chest GUI slots & lore to config/skyprofit_gui_dump.txt. */
    public void dumpCurrentGui() {
        Minecraft mc = Minecraft.getMinecraft();
        if (!(mc.currentScreen instanceof GuiChest)) {
            say("Open a Fakepixel Bazaar or AH menu first, then press F8 inside it.");
            return;
        }
        GuiChest gui = (GuiChest) mc.currentScreen;
        if (!(gui.inventorySlots instanceof ContainerChest)) return;
        ContainerChest cc = (ContainerChest) gui.inventorySlots;
        IInventory lower = cc.getLowerChestInventory();
        String title = getContainerTitle(cc);

        PrintWriter pw = null;
        int count = 0;
        try {
            pw = new PrintWriter(new FileWriter(dumpFile));
            pw.println("GUI Title: " + title);
            int size = lower.getSizeInventory();
            for (int i = 0; i < size; i++) {
                Slot s = cc.getSlot(i);
                if (!s.getHasStack()) continue;
                ItemStack st = s.getStack();
                String name = StringUtils.stripControlCodes(st.getDisplayName()).trim();
                if (name.isEmpty()) continue;
                count++;
                pw.println("[" + i + "] " + name + " (id=" + readSkyBlockId(st) + ")");
                for (String l : readCleanLore(st)) {
                    pw.println("    " + l);
                }
            }
            say("Dumped " + count + " items from \"" + title + "\" to config/skyprofit_gui_dump.txt");
        } catch (Exception ex) {
            say("Dump failed: " + ex.getMessage());
        } finally {
            if (pw != null) pw.close();
        }
    }
}
