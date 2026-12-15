package com.example.skyprofit;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.event.ClickEvent;
import net.minecraft.event.HoverEvent;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.StringUtils;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Watches all active Fakepixel Bazaar Buy Orders & Sell Offers in "Manage Orders"
 * (including multiple orders for the same item) and queues clickable chat alerts on every undercut.
 */
public class OrderWatcher {
    private static final Pattern PRICE_PREFIX_RE = Pattern.compile(
            "(?:price\\s*per\\s*unit|unit\\s*price)\\s*:?\\s*([0-9,]+(?:\\.[0-9]+)?[kmb]?)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern PRICE_EACH_RE = Pattern.compile(
            "([0-9,]+(?:\\.[0-9]+)?[kmb]?)\\s*(?:coins?\\s*)?each",
            Pattern.CASE_INSENSITIVE
    );

    public static class ActiveOrder {
        public String id;
        public String name;
        public boolean isBuy;
        public double unitPrice;
        public boolean undercut;
        public boolean alerted;
        public long seenAt;
    }

    private final Map<String, ActiveOrder> orders = new ConcurrentHashMap<String, ActiveOrder>();
    private final Queue<String> pendingAlerts = new ConcurrentLinkedQueue<String>();
    private int lastManageHash = 0;

    public int getActiveOrderCount() {
        return orders.size();
    }

    public int getUndercutCount() {
        int n = 0;
        for (ActiveOrder o : orders.values()) {
            if (o.undercut) n++;
        }
        return n;
    }

    public List<ActiveOrder> getOrders() {
        return new ArrayList<ActiveOrder>(orders.values());
    }

    public void clear() {
        orders.clear();
        pendingAlerts.clear();
        lastManageHash = 0;
    }

    /** Removes an active order from watch list when chat reports it filled, claimed, or cancelled. */
    public void onOrderChatUpdate(String cleanChat) {
        if (cleanChat == null || orders.isEmpty()) return;
        String low = cleanChat.toLowerCase(Locale.ROOT);
        List<String> toRemove = new ArrayList<String>();
        for (Map.Entry<String, ActiveOrder> en : orders.entrySet()) {
            ActiveOrder o = en.getValue();
            if (o != null && o.name != null && !o.name.isEmpty() && low.contains(o.name.toLowerCase(Locale.ROOT))) {
                boolean matchesType = (o.isBuy && (low.contains("buy") || low.contains("bought") || low.contains("refund")))
                        || (!o.isBuy && (low.contains("sell") || low.contains("sold") || low.contains("selling")));
                if (matchesType) {
                    toRemove.add(en.getKey());
                }
            }
        }
        for (String k : toRemove) orders.remove(k);
    }

    public void checkAgainstMarket(Map<String, BazaarApi.Product> market) {
        Config c = SkyProfit.config;
        if (c == null || !c.orderWatcherEnabled || orders.isEmpty() || market == null) return;

        for (ActiveOrder o : orders.values()) {
            BazaarApi.Product p = market.get(o.id);
            if (p == null) continue;
            boolean outbid = false;
            double marketPrice = 0;
            if (o.isBuy && p.instantSell > o.unitPrice + 0.05) {
                outbid = true;
                marketPrice = p.instantSell;
            } else if (!o.isBuy && p.instantBuy > 0 && p.instantBuy < o.unitPrice - 0.05) {
                outbid = true;
                marketPrice = p.instantBuy;
            }
            o.undercut = outbid;
            if (outbid && !o.alerted) {
                o.alerted = true;
                String kind = o.isBuy ? "BUY" : "SELL";
                pendingAlerts.add(kind + " " + o.name + " (Yours: " + Overlay.fmt(o.unitPrice)
                        + " vs Market: " + Overlay.fmt(marketPrice) + ")");
            } else if (!outbid) {
                o.alerted = false;
            }
        }
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || mc.theWorld == null) return;
        Config c = SkyProfit.config;
        if (c == null || !c.orderWatcherEnabled) return;

        boolean playedSound = false;
        String alert;
        while ((alert = pendingAlerts.poll()) != null) {
            ChatComponentText comp = new ChatComponentText("\u00a7c[SkyProfit Undercut] \u00a7f" + alert + " \u00a7e[Click to open /bz]");
            comp.getChatStyle().setChatClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/bz"));
            comp.getChatStyle().setChatHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                    new ChatComponentText("\u00a7aClick to open /bz and relist your order")));
            mc.thePlayer.addChatMessage(comp);
            if (c.alertSound && !playedSound) {
                mc.thePlayer.playSound("note.bass", 0.9f, 0.7f);
                playedSound = true;
            }
        }

        if (!(mc.currentScreen instanceof GuiChest)) {
            lastManageHash = 0;
            return;
        }
        GuiChest gui = (GuiChest) mc.currentScreen;
        if (!(gui.inventorySlots instanceof ContainerChest)) return;
        ContainerChest cc = (ContainerChest) gui.inventorySlots;
        IInventory lower = cc.getLowerChestInventory();
        String title = FakepixelScanner.getContainerTitle(cc).toLowerCase(Locale.ROOT);
        if (!title.contains("your bazaar orders") && !title.contains("manage orders") && !title.contains("your orders")) {
            return;
        }

        int h = FakepixelScanner.computeChestHash(cc);
        if (h == lastManageHash) return;
        lastManageHash = h;
        scanOrdersMenu(cc);
    }

    private void scanOrdersMenu(ContainerChest cc) {
        IInventory lower = cc.getLowerChestInventory();
        int size = lower.getSizeInventory();
        Map<String, ActiveOrder> fresh = new ConcurrentHashMap<String, ActiveOrder>();
        long now = System.currentTimeMillis();

        for (int i = 0; i < size; i++) {
            Slot s = cc.getSlot(i);
            if (!s.getHasStack()) continue;
            ItemStack st = s.getStack();
            String disp = StringUtils.stripControlCodes(st.getDisplayName()).trim();
            String low = disp.toLowerCase(Locale.ROOT);

            boolean isBuy = low.startsWith("buy ") || low.startsWith("buy:");
            boolean isSell = low.startsWith("sell ") || low.startsWith("sell:");
            if (!isBuy && !isSell) continue;

            List<String> lore = FakepixelScanner.readCleanLore(st);
            boolean filled = false;
            double unitPrice = 0;
            for (String line : lore) {
                String l = line.toLowerCase(Locale.ROOT);
                if (l.contains("100%") || l.contains("filled!")) filled = true;
                Matcher m1 = PRICE_PREFIX_RE.matcher(line);
                if (m1.find()) {
                    double v = FakepixelScanner.parseCompactNumber(m1.group(1));
                    if (v > 0) unitPrice = v;
                } else {
                    Matcher m2 = PRICE_EACH_RE.matcher(line);
                    if (m2.find()) {
                        double v = FakepixelScanner.parseCompactNumber(m2.group(1));
                        if (v > 0) unitPrice = v;
                    }
                }
            }
            if (filled || unitPrice <= 0) continue;

            String itemName = disp.replaceFirst("(?i)^(?:buy|sell)\\s*:?\\s*", "").trim();
            if (itemName.isEmpty()) continue;

            String nbtId = FakepixelScanner.readSkyBlockId(st);
            String id = (nbtId != null && !nbtId.isEmpty())
                    ? nbtId.toUpperCase(Locale.ROOT)
                    : BazaarApi.normalizeToId(itemName);
            String key = (isBuy ? "B:" : "S:") + id + ":" + i;

            ActiveOrder prev = orders.get(key);
            ActiveOrder ao = new ActiveOrder();
            ao.id = id;
            ao.name = itemName;
            ao.isBuy = isBuy;
            ao.unitPrice = unitPrice;
            ao.seenAt = now;
            ao.alerted = prev != null && prev.alerted && Math.abs(prev.unitPrice - unitPrice) < 0.05;
            fresh.put(key, ao);
        }

        orders.clear();
        orders.putAll(fresh);
        checkAgainstMarket(SkyProfit.bazaar.getProducts());
    }
}
