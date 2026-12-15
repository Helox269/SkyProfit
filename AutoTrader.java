package com.example.skyprofit;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.client.gui.inventory.GuiEditSign;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntitySign;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.StringUtils;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;

/**
 * Automates Bazaar orders with pipe-separated Fakepixel/Hypixel aliases,
 * content-hash menu transition detection (supports in-place Spigot chest updates),
 * lore-aware claiming, budget-guarded craft/NPC orders, and continuous auto-flip loops.
 */
public class AutoTrader {
    private static final Field SIGN_FIELD;

    static {
        Field f = null;
        try {
            f = ReflectionHelper.findField(GuiEditSign.class, "tileSign", "field_146848_f");
        } catch (Exception ignored) {
            for (Field df : GuiEditSign.class.getDeclaredFields()) {
                if (df.getType() == TileEntitySign.class) {
                    df.setAccessible(true);
                    f = df;
                    break;
                }
            }
        }
        SIGN_FIELD = f;
    }

    public static boolean isSignReflectionOk() {
        return SIGN_FIELD != null;
    }

    private abstract static class Step {
        final boolean optional;
        Step(boolean optional) { this.optional = optional; }
        abstract boolean run(Minecraft mc, AutoTrader trader);
        abstract String label();
    }

    private static class Cmd extends Step {
        final String cmd;
        Cmd(String cmd) { super(false); this.cmd = cmd; }
        boolean run(Minecraft mc, AutoTrader trader) {
            trader.lastWindowId = -1;
            trader.lastGuiHash = 0;
            mc.thePlayer.sendChatMessage(cmd);
            return true;
        }
        String label() { return cmd; }
    }

    private static class Click extends Step {
        final String[] needles;
        final String displayLabel;
        final boolean searchLore;
        final boolean requireNewMenu;

        Click(String pipeAliases, boolean optional, boolean searchLore, boolean requireNewMenu) {
            super(optional);
            this.displayLabel = pipeAliases;
            String[] parts = pipeAliases.split("\\|");
            this.needles = new String[parts.length];
            for (int i = 0; i < parts.length; i++) {
                this.needles[i] = parts[i].trim().toLowerCase(Locale.ROOT);
            }
            this.searchLore = searchLore;
            this.requireNewMenu = requireNewMenu;
        }

        boolean run(Minecraft mc, AutoTrader trader) {
            if (!(mc.currentScreen instanceof GuiChest)) return false;
            GuiChest gui = (GuiChest) mc.currentScreen;
            if (!(gui.inventorySlots instanceof ContainerChest)) return false;
            ContainerChest cc = (ContainerChest) gui.inventorySlots;

            int currentHash = FakepixelScanner.computeChestHash(cc);
            // Allow transition when EITHER windowId changed OR chest slots changed in-place
            if (requireNewMenu && trader.lastWindowId != -1
                    && cc.windowId == trader.lastWindowId && currentHash == trader.lastGuiHash) {
                return false;
            }

            int lower = cc.getLowerChestInventory().getSizeInventory();
            int partialSlot = -1;
            int loreSlot = -1;

            for (int i = 0; i < lower; i++) {
                Slot s = cc.getSlot(i);
                if (!s.getHasStack()) continue;
                ItemStack stack = s.getStack();
                String name = StringUtils.stripControlCodes(stack.getDisplayName()).trim().toLowerCase(Locale.ROOT);

                if (!searchLore) {
                    for (String needle : needles) {
                        if (needle.isEmpty()) continue;
                        if (name.equals(needle)) {
                            trader.lastWindowId = cc.windowId;
                            trader.lastGuiHash = currentHash;
                            mc.playerController.windowClick(cc.windowId, i, 0, 0, mc.thePlayer);
                            return true;
                        }
                        if (partialSlot == -1 && name.contains(needle)) {
                            partialSlot = i;
                        }
                    }
                } else {
                    for (String needle : needles) {
                        if (needle.isEmpty()) continue;
                        if (name.contains(needle) || loreContains(stack, needle)) {
                            loreSlot = i;
                            break;
                        }
                    }
                    if (loreSlot != -1) break;
                }
            }

            int chosen = searchLore ? loreSlot : partialSlot;
            if (chosen != -1) {
                trader.lastWindowId = cc.windowId;
                trader.lastGuiHash = currentHash;
                mc.playerController.windowClick(cc.windowId, chosen, 0, 0, mc.thePlayer);
                return true;
            }
            return false;
        }

        private static boolean loreContains(ItemStack stack, String needleLower) {
            if (stack == null || !stack.hasTagCompound()) return false;
            NBTTagCompound tag = stack.getTagCompound();
            if (!tag.hasKey("display", 10)) return false;
            NBTTagCompound disp = tag.getCompoundTag("display");
            if (!disp.hasKey("Lore", 9)) return false;
            NBTTagList lore = disp.getTagList("Lore", 8);
            for (int i = 0; i < lore.tagCount(); i++) {
                String line = StringUtils.stripControlCodes(lore.getStringTagAt(i)).toLowerCase(Locale.ROOT);
                if (line.contains(needleLower)) return true;
            }
            return false;
        }

        boolean canSeeTarget(Minecraft mc) {
            if (searchLore || !(mc.currentScreen instanceof GuiChest)) return false;
            GuiChest gui = (GuiChest) mc.currentScreen;
            if (!(gui.inventorySlots instanceof ContainerChest)) return false;
            ContainerChest cc = (ContainerChest) gui.inventorySlots;
            int lower = cc.getLowerChestInventory().getSizeInventory();
            for (int i = 0; i < lower; i++) {
                Slot s = cc.getSlot(i);
                if (!s.getHasStack()) continue;
                String name = StringUtils.stripControlCodes(s.getStack().getDisplayName()).trim().toLowerCase(Locale.ROOT);
                for (String needle : needles) {
                    if (!needle.isEmpty() && (name.equals(needle) || name.contains(needle))) return true;
                }
            }
            return false;
        }

        String label() { return (searchLore ? "click lore \"" : "click \"") + displayLabel + "\""; }
    }

    private static class Sign extends Step {
        final String text;
        private long openedAt = 0;
        Sign(String text) { super(false); this.text = text; }
        boolean run(Minecraft mc, AutoTrader trader) {
            if (!(mc.currentScreen instanceof GuiEditSign) || SIGN_FIELD == null) return false;
            long now = System.currentTimeMillis();
            if (openedAt == 0) {
                openedAt = now;
                return false;
            }
            if (now - openedAt < 150) return false;
            try {
                TileEntitySign tile = (TileEntitySign) SIGN_FIELD.get(mc.currentScreen);
                if (tile == null || tile.signText == null) return false;
                tile.signText[0] = new ChatComponentText(text);
                tile.markDirty();
                trader.lastWindowId = -1;
                trader.lastGuiHash = 0;
                mc.displayGuiScreen(null);
                return true;
            } catch (Exception e) {
                return false;
            }
        }
        String label() { return "type \"" + text + "\" on sign"; }
    }

    private static class CloseGui extends Step {
        CloseGui() { super(true); }
        boolean run(Minecraft mc, AutoTrader trader) {
            trader.lastWindowId = -1;
            trader.lastGuiHash = 0;
            if (mc.currentScreen instanceof GuiChest && mc.thePlayer != null) mc.thePlayer.closeScreen();
            else if (mc.currentScreen != null) mc.displayGuiScreen(null);
            return true;
        }
        String label() { return "close GUI"; }
    }

    public enum LoopStage { IDLE, WAIT_BUY_FILL, CLAIM_AND_SELL, WAIT_SELL_FILL, CLAIM_COINS }

    private final Deque<Step> queue = new ArrayDeque<Step>();
    private Step current;
    private long notBefore, deadline;
    private long lastTriggerMs = 0;
    private int lastWindowId = -1;
    private int lastGuiHash = 0;
    private volatile LoopStage loopStage = LoopStage.IDLE;
    private long loopStageStartedAt = 0;
    private BazaarApi.Flip loopFlip = null;
    private long nextLoopActionAt = 0;
    public volatile String status = "idle";

    public boolean busy() { return current != null || !queue.isEmpty(); }

    public void cancel() {
        queue.clear();
        current = null;
        lastWindowId = -1;
        lastGuiHash = 0;
        loopStage = LoopStage.IDLE;
        loopFlip = null;
        status = "idle";
    }

    public void onBuyOrderFilled() {
        if (SkyProfit.config.autoLoopEnabled && loopStage == LoopStage.WAIT_BUY_FILL && loopFlip != null) {
            loopStage = LoopStage.CLAIM_AND_SELL;
            loopStageStartedAt = System.currentTimeMillis();
            nextLoopActionAt = loopStageStartedAt + 600;
        }
    }

    public void onSellOfferFilled() {
        if (SkyProfit.config.autoLoopEnabled && loopStage == LoopStage.WAIT_SELL_FILL) {
            loopStage = LoopStage.CLAIM_COINS;
            loopStageStartedAt = System.currentTimeMillis();
            nextLoopActionAt = loopStageStartedAt + 600;
        }
    }

    private void msg(String s) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer != null) mc.thePlayer.addChatMessage(new ChatComponentText("\u00a76[SkyProfit] \u00a7f" + s));
    }

    public void buyOrder(BazaarApi.Flip f) {
        Config c = SkyProfit.config;
        if (!guardGeneric(c, f != null, "No flip selected.")) return;
        int qty = (int) Math.min(c.orderQuantity, Math.floor(c.maxCoinsPerOrder / f.buyAt));
        if (qty < 1) { msg("maxCoinsPerOrder is too low for " + f.name); return; }
        queueBuySteps(c, f.name, qty);
        status = "buy " + qty + "x " + f.name;
        msg("Placing buy order: " + qty + "x " + f.name + " (Delete to abort)");
    }

    public void buyNpcFlip(BazaarApi.NpcFlip nf) {
        Config c = SkyProfit.config;
        if (!guardGeneric(c, nf != null, "No NPC flip selected.")) return;
        int qty = (int) Math.min(c.orderQuantity, Math.floor(c.maxCoinsPerOrder / nf.buyAt));
        if (qty < 1) { msg("maxCoinsPerOrder is too low for " + nf.name); return; }
        queueBuySteps(c, nf.name, qty);
        status = "npc-buy " + qty + "x " + nf.name;
        msg("Ordering " + qty + "x " + nf.name + " for NPC flip (Delete to abort)");
    }

    public void buyCraftInput(BazaarApi.CraftFlip cf) {
        Config c = SkyProfit.config;
        if (!guardGeneric(c, cf != null, "No craft flip selected.")) return;
        if (cf.cost > c.maxCoinsPerOrder) {
            msg("Craft cost (" + Overlay.fmt(cf.cost) + ") exceeds maxCoinsPerOrder (" + Overlay.fmt(c.maxCoinsPerOrder) + "). Use /sp set budget.");
            return;
        }
        String rawName = BazaarApi.prettyName(cf.inputId);
        queueBuySteps(c, rawName, cf.ratio);
        status = "craft-buy " + cf.ratio + "x " + rawName;
        msg("Ordering " + cf.ratio + "x " + rawName + " for craft flip (Delete to abort)");
    }

    public void sellCraftOutput(BazaarApi.CraftFlip cf) {
        Config c = SkyProfit.config;
        if (!guardGeneric(c, cf != null, "No craft flip selected.")) return;
        queueSellSteps(c, cf.name);
        status = "craft-sell " + cf.name;
        msg("Placing sell offer for crafted " + cf.name + " (Delete to abort)");
    }

    private void queueBuySteps(Config c, String itemName, int qty) {
        queue.add(new Cmd("/bz " + itemName));
        if (!c.skipSearchClick) queue.add(new Click(itemName, true, false, false));
        queue.add(new Click(c.labelBuyOrder, false, false, false));
        queue.add(new Click(c.labelCustomAmount, false, false, true));
        queue.add(new Sign(String.valueOf(qty)));
        queue.add(new Click(c.labelBuyPrice, false, false, false));
        queue.add(new Click(c.labelConfirmBuy, false, false, true));
    }

    public void sellOffer(BazaarApi.Flip f) {
        Config c = SkyProfit.config;
        if (!guardGeneric(c, f != null, "No flip selected.")) return;
        queueSellSteps(c, f.name);
        status = "sell " + f.name;
        msg("Placing sell offer: " + f.name + " (Delete to abort)");
    }

    private void queueSellSteps(Config c, String itemName) {
        queue.add(new Cmd("/bz " + itemName));
        if (!c.skipSearchClick) queue.add(new Click(itemName, true, false, false));
        queue.add(new Click(c.labelSellOffer, false, false, false));
        queue.add(new Click(c.labelSellPrice, false, false, true));
        queue.add(new Click(c.labelConfirmSell, false, false, true));
    }

    public void claimOrders() {
        Config c = SkyProfit.config;
        if (!guardGeneric(c, true, "")) return;
        queueClaimSteps(c);
        status = "claiming orders";
        msg("Claiming ready Bazaar orders...");
    }

    private void queueClaimSteps(Config c) {
        queue.add(new Cmd("/bz"));
        queue.add(new Click(c.labelManageOrders, false, false, false));
        queue.add(new Click(c.labelClaimOrder, true, true, true));
        queue.add(new Click(c.labelClaimOrder, true, true, false));
        queue.add(new CloseGui());
    }

    private void queueCancelStaleOrder(Config c, String itemName) {
        queue.add(new Cmd("/bz"));
        queue.add(new Click(c.labelManageOrders, false, false, false));
        queue.add(new Click(itemName, true, false, true));
        queue.add(new Click(c.labelCancelOrder, true, false, true));
        queue.add(new CloseGui());
    }

    private boolean guardGeneric(Config c, boolean hasTarget, String missingMsg) {
        long now = System.currentTimeMillis();
        if (now - lastTriggerMs < 600) return false;
        lastTriggerMs = now;
        if (!hasTarget) { msg(missingMsg); return false; }
        if (!c.autoTradeEnabled) { msg("Auto-trade is OFF. Turn it on in SkyProfit settings."); return false; }
        if (busy()) { msg("Already running. Press Delete or /sp cancel first."); return false; }
        if (SkyProfit.fpScanner != null && SkyProfit.fpScanner.isScanning()) {
            msg("Stop /bz scan first (Delete)."); return false;
        }
        return true;
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || mc.theWorld == null) {
            if (busy() || loopStage != LoopStage.IDLE) cancel();
            return;
        }
        Config c = SkyProfit.config;
        long now = System.currentTimeMillis();

        if (current == null && !queue.isEmpty()) {
            current = queue.poll();
            long start = Math.max(now, notBefore);
            deadline = start + (current.optional ? 2500 : c.stepTimeoutMs);
        }

        if (current != null) {
            if (now < notBefore) return;
            // Auto-skip optional search-result click immediately if the next required button is already visible
            if (current.optional && !queue.isEmpty() && queue.peek() instanceof Click && mc.currentScreen instanceof GuiChest) {
                Click nextClick = (Click) queue.peek();
                if (nextClick.canSeeTarget(mc)) {
                    current = null;
                    return;
                }
            }
            if (current.run(mc, this)) {
                current = null;
                notBefore = now + c.clickDelayMs;
                if (queue.isEmpty() && !c.autoLoopEnabled) status = "done";
            } else if (now > deadline) {
                if (current.optional) {
                    current = null;
                } else {
                    msg("Timed out at step: " + current.label() + ". Press F8 inside the menu to dump Fakepixel labels.");
                    cancel();
                    status = "failed";
                }
            }
            return;
        }

        if (!c.autoLoopEnabled) {
            if (loopStage != LoopStage.IDLE) {
                loopStage = LoopStage.IDLE;
                loopFlip = null;
            }
            return;
        }

        if (!c.autoTradeEnabled) {
            c.autoLoopEnabled = false;
            c.save();
            cancel();
            msg("Auto-Loop disabled because Auto-trade is OFF.");
            return;
        }

        if (SkyProfit.tracker != null && SkyProfit.tracker.spent >= c.maxSessionSpend) {
            c.autoLoopEnabled = false;
            c.save();
            cancel();
            msg("Auto-Loop stopped: reached maxSessionSpend limit.");
            return;
        }

        long timeoutMs = c.loopOrderTimeoutSec * 1000L;
        if ((loopStage == LoopStage.WAIT_BUY_FILL || loopStage == LoopStage.WAIT_SELL_FILL)
                && loopFlip != null && (now - loopStageStartedAt) > timeoutMs) {
            if (c.autoRelistOnTimeout) {
                msg("Order for " + loopFlip.name + " timed out (" + c.loopOrderTimeoutSec + "s). Cancelling & restarting...");
                queueCancelStaleOrder(c, loopFlip.name);
                loopStage = LoopStage.IDLE;
                loopFlip = null;
                nextLoopActionAt = now + c.loopCooldownMs;
                status = "loop: relisting";
            } else {
                msg("Order for " + loopFlip.name + " unfilled after " + c.loopOrderTimeoutSec + "s (likely undercut).");
                loopStageStartedAt = now;
            }
            return;
        }

        if (now < nextLoopActionAt) return;

        if (loopStage == LoopStage.IDLE) {
            BazaarApi.Flip target = SkyProfit.getSelectedBazaarFlip();
            if (target == null) {
                status = "loop: waiting flips";
                nextLoopActionAt = now + 2000;
                return;
            }
            int qty = (int) Math.min(c.orderQuantity, Math.floor(c.maxCoinsPerOrder / target.buyAt));
            if (qty < 1) {
                status = "loop: budget low";
                nextLoopActionAt = now + 3000;
                return;
            }
            loopFlip = target;
            queueBuySteps(c, target.name, qty);
            loopStage = LoopStage.WAIT_BUY_FILL;
            loopStageStartedAt = now;
            status = "loop: wait buy " + target.name;
        } else if (loopStage == LoopStage.CLAIM_AND_SELL && loopFlip != null) {
            queueClaimSteps(c);
            queueSellSteps(c, loopFlip.name);
            loopStage = LoopStage.WAIT_SELL_FILL;
            loopStageStartedAt = now;
            status = "loop: wait sell " + loopFlip.name;
        } else if (loopStage == LoopStage.CLAIM_COINS) {
            queueClaimSteps(c);
            loopStage = LoopStage.IDLE;
            loopFlip = null;
            nextLoopActionAt = now + c.loopCooldownMs;
            status = "loop: cooldown";
        }
    }
}
