package com.example.skyprofit;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.event.ClickEvent;
import net.minecraft.event.HoverEvent;
import net.minecraft.util.ChatComponentText;
import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.InputEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.input.Keyboard;

import java.io.File;
import java.util.List;
import java.util.Locale;

@Mod(modid = SkyProfit.MODID, name = "SkyProfit Fakepixel Verified", version = "6.3.0",
        clientSideOnly = true, acceptedMinecraftVersions = "[1.8.9]", acceptableRemoteVersions = "*")
public class SkyProfit {
    public static final String MODID = "skyprofit";

    public enum Mode { METHODS, BAZAAR, AH, CRAFT, NPC, MINION, LOOT, INV }

    public static Config config;
    public static BazaarApi bazaar;
    public static MinionCalc minions;
    public static AutoTrader trader;
    public static ChatTracker tracker;
    public static FakepixelScanner fpScanner;
    public static AhScanner ahScanner;
    public static ScoreboardTracker scoreboard;
    public static ExperimentHelper expHelper;
    public static OrderWatcher orderWatcher;
    public static LootTracker lootTracker;

    public static Mode mode = Mode.METHODS;
    public static int selected = 0;
    public static boolean openGuiNextTick = false;
    public static volatile BazaarApi.Flip pendingAlert = null;

    private KeyBinding keyGui, keyMode, keyNext, keyOpen, keyScan, keyBuy, keySell, keyClaim, keyLoop, keyDump, keyCancel;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent e) {
        File dir = e.getModConfigurationDirectory();
        config = Config.load(new File(dir, "skyprofit.json"));
        minions = new MinionCalc(dir);
        bazaar = new BazaarApi(dir);
        trader = new AutoTrader();
        tracker = new ChatTracker();
        fpScanner = new FakepixelScanner(dir);
        ahScanner = new AhScanner(dir);
        scoreboard = new ScoreboardTracker();
        expHelper = new ExperimentHelper();
        orderWatcher = new OrderWatcher();
        lootTracker = new LootTracker();
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent e) {
        keyGui = new KeyBinding("Open SkyProfit settings", Keyboard.KEY_RSHIFT, "SkyProfit");
        keyMode = new KeyBinding("Cycle SkyProfit mode", Keyboard.KEY_J, "SkyProfit");
        keyNext = new KeyBinding("Select next flip", Keyboard.KEY_K, "SkyProfit");
        keyOpen = new KeyBinding("Quick-open /bz or /ah (selected)", Keyboard.KEY_H, "SkyProfit");
        keyScan = new KeyBinding("Auto-scan Fakepixel /bz", Keyboard.KEY_G, "SkyProfit");
        keyBuy = new KeyBinding("Place buy order (selected flip)", Keyboard.KEY_B, "SkyProfit");
        keySell = new KeyBinding("Place sell offer (selected flip)", Keyboard.KEY_N, "SkyProfit");
        keyClaim = new KeyBinding("Claim ready Bazaar orders", Keyboard.KEY_C, "SkyProfit");
        keyLoop = new KeyBinding("Toggle continuous auto-flip loop", Keyboard.KEY_L, "SkyProfit");
        keyDump = new KeyBinding("Dump open GUI labels (debug)", Keyboard.KEY_F8, "SkyProfit");
        keyCancel = new KeyBinding("Emergency stop all macros/scans", Keyboard.KEY_DELETE, "SkyProfit");

        for (KeyBinding k : new KeyBinding[]{keyGui, keyMode, keyNext, keyOpen, keyScan, keyBuy, keySell, keyClaim, keyLoop, keyDump, keyCancel}) {
            ClientRegistry.registerKeyBinding(k);
        }

        ClientCommandHandler.instance.registerCommand(new SkyProfitCommand());
        MinecraftForge.EVENT_BUS.register(this);
        MinecraftForge.EVENT_BUS.register(new Overlay());
        MinecraftForge.EVENT_BUS.register(new GuiOverlay());
        MinecraftForge.EVENT_BUS.register(trader);
        MinecraftForge.EVENT_BUS.register(tracker);
        MinecraftForge.EVENT_BUS.register(fpScanner);
        MinecraftForge.EVENT_BUS.register(ahScanner);
        MinecraftForge.EVENT_BUS.register(scoreboard);
        MinecraftForge.EVENT_BUS.register(expHelper);
        MinecraftForge.EVENT_BUS.register(orderWatcher);
        MinecraftForge.EVENT_BUS.register(lootTracker);
        bazaar.start();
    }

    public static void toggleMode() {
        Mode[] all = Mode.values();
        mode = all[(mode.ordinal() + 1) % all.length];
        selected = 0;
    }

    public static void stopAllAutomation() {
        if (config != null && config.autoLoopEnabled) {
            config.autoLoopEnabled = false;
            config.save();
        }
        if (trader != null) trader.cancel();
        if (fpScanner != null) fpScanner.stopAutoScan(false);
        if (ahScanner != null) ahScanner.stopAutoScan(false);
    }

    /** Quickly opens /bz for the active flip, or copies AH snipe name & opens /ah. */
    public static void quickOpenSelected() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null) return;
        if (mode == Mode.AH) {
            AhScanner.AhSnipe sn = getSelectedAhSnipe();
            if (sn == null) {
                mc.thePlayer.sendChatMessage("/ah");
                return;
            }
            GuiScreen.setClipboardString(sn.name);
            mc.thePlayer.addChatMessage(new ChatComponentText("\u00a76[SkyProfit] \u00a7fCopied \u00a7e" + sn.name + " \u00a7fto clipboard & opening /ah"));
            mc.thePlayer.sendChatMessage("/ah");
        } else if (mode == Mode.CRAFT) {
            BazaarApi.CraftFlip cf = getSelectedCraftFlip();
            if (cf != null) mc.thePlayer.sendChatMessage("/bz " + BazaarApi.prettyName(cf.inputId));
        } else if (mode == Mode.NPC) {
            BazaarApi.NpcFlip nf = getSelectedNpcFlip();
            if (nf != null) mc.thePlayer.sendChatMessage("/bz " + nf.name);
        } else {
            BazaarApi.Flip f = getSelectedBazaarFlip();
            if (f != null) mc.thePlayer.sendChatMessage("/bz " + f.name);
            else mc.thePlayer.sendChatMessage("/bz");
        }
    }

    public static BazaarApi.Flip getSelectedBazaarFlip() {
        List<BazaarApi.Flip> flips = bazaar.getFlips();
        if (flips.isEmpty()) return null;
        int n = Math.min(config.topN, flips.size());
        if (selected >= n) selected = 0;
        return flips.get(selected);
    }

    public static BazaarApi.CraftFlip getSelectedCraftFlip() {
        List<BazaarApi.CraftFlip> flips = bazaar.getCraftFlips();
        if (flips.isEmpty()) return null;
        int n = Math.min(config.topN, flips.size());
        if (selected >= n) selected = 0;
        return flips.get(selected);
    }

    public static BazaarApi.NpcFlip getSelectedNpcFlip() {
        List<BazaarApi.NpcFlip> flips = bazaar.getNpcFlips();
        if (flips.isEmpty()) return null;
        int n = Math.min(config.topN, flips.size());
        if (selected >= n) selected = 0;
        return flips.get(selected);
    }

    public static AhScanner.AhSnipe getSelectedAhSnipe() {
        List<AhScanner.AhSnipe> snipes = ahScanner.getSnipes();
        if (snipes.isEmpty()) return null;
        int n = Math.min(config.topN, snipes.size());
        if (selected >= n) selected = 0;
        return snipes.get(selected);
    }

    private int activeListSize() {
        if (mode == Mode.CRAFT) return bazaar.getCraftFlips().size();
        if (mode == Mode.NPC) return bazaar.getNpcFlips().size();
        if (mode == Mode.AH) return ahScanner.getSnipes().size();
        return bazaar.getFlips().size();
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || mc.theWorld == null) return;

        if (openGuiNextTick) {
            openGuiNextTick = false;
            mc.displayGuiScreen(new SkyProfitScreen());
        }

        BazaarApi.Flip alert = pendingAlert;
        if (alert != null) {
            pendingAlert = null;
            ChatComponentText comp = new ChatComponentText(
                    "\u00a76[SkyProfit Sniper] \u00a7e" + alert.name + " \u00a7a+" + Overlay.fmt(alert.net)
                            + " \u00a77(" + String.format(Locale.ROOT, "%.1f", alert.pct) + "%) \u00a7b[Open /bz]");
            comp.getChatStyle().setChatClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/bz " + alert.name));
            comp.getChatStyle().setChatHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                    new ChatComponentText("\u00a7aClick to open /bz " + alert.name)));
            mc.thePlayer.addChatMessage(comp);
            if (config.alertSound) {
                mc.thePlayer.playSound("note.pling", 0.8f, 1.4f);
            }
        }
    }

    @SubscribeEvent
    public void onKey(InputEvent.KeyInputEvent e) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.currentScreen != null) return;

        if (keyGui.isPressed()) mc.displayGuiScreen(new SkyProfitScreen());
        if (keyMode.isPressed()) toggleMode();
        if (keyNext.isPressed()) {
            int n = Math.max(1, Math.min(config.topN, activeListSize()));
            selected = (selected + 1) % n;
        }
        if (keyOpen.isPressed()) quickOpenSelected();
        if (keyScan.isPressed()) fpScanner.startAutoScan();
        if (keyBuy.isPressed()) {
            if (mode == Mode.CRAFT) {
                trader.buyCraftInput(getSelectedCraftFlip());
            } else if (mode == Mode.NPC) {
                trader.buyNpcFlip(getSelectedNpcFlip());
            } else if (mode == Mode.AH) {
                quickOpenSelected();
            } else if (mode == Mode.BAZAAR || mode == Mode.METHODS) {
                trader.buyOrder(getSelectedBazaarFlip());
            } else if (mc.thePlayer != null) {
                mc.thePlayer.addChatMessage(new ChatComponentText("\u00a76[SkyProfit] \u00a77Switch to BAZAAR, CRAFT, or NPC mode (J) to place buy orders."));
            }
        }
        if (keySell.isPressed()) {
            if (mode == Mode.CRAFT) {
                trader.sellCraftOutput(getSelectedCraftFlip());
            } else if (mode == Mode.BAZAAR || mode == Mode.METHODS) {
                trader.sellOffer(getSelectedBazaarFlip());
            } else if (mc.thePlayer != null) {
                mc.thePlayer.addChatMessage(new ChatComponentText("\u00a76[SkyProfit] \u00a77Switch to BAZAAR or CRAFT mode (J) to place sell offers."));
            }
        }
        if (keyClaim.isPressed()) trader.claimOrders();
        if (keyLoop.isPressed()) {
            config.autoLoopEnabled = !config.autoLoopEnabled;
            if (config.autoLoopEnabled) config.autoTradeEnabled = true;
            else trader.cancel();
            config.save();
            if (mc.thePlayer != null) {
                mc.thePlayer.addChatMessage(new ChatComponentText(
                        "\u00a76[SkyProfit] \u00a7fAuto-Flip Loop: " + (config.autoLoopEnabled ? "\u00a7aON" : "\u00a7cOFF")));
            }
        }
        if (keyCancel.isPressed()) stopAllAutomation();
    }

    @SubscribeEvent
    public void onGuiKey(GuiScreenEvent.KeyboardInputEvent.Pre e) {
        if (!Keyboard.getEventKeyState()) return;
        int code = Keyboard.getEventKey();
        if (code <= 0) return;
        if (code == keyCancel.getKeyCode() && !(e.gui instanceof GuiChat)) {
            stopAllAutomation();
        } else if (code == keyDump.getKeyCode() && e.gui instanceof GuiChest) {
            fpScanner.dumpCurrentGui();
        }
    }
}
