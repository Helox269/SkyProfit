package com.example.skyprofit;

import net.minecraft.client.Minecraft;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.event.ClickEvent;
import net.minecraft.event.HoverEvent;
import net.minecraft.util.BlockPos;
import net.minecraft.util.ChatComponentText;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Client-side /skyprofit (/sp) command with clickable flips, tab-completion & Fakepixel Pro tools. */
public class SkyProfitCommand extends CommandBase {
    private static final String[] SUBS = {
            "help", "status", "gui", "mode", "source", "pursefilter", "ahtax", "calc", "scan", "ahscan", "open", "select",
            "orders", "loot", "fuel", "soil", "clearcache", "dumpgui",
            "antiafk", "loop", "claim", "cancel", "sort", "search", "top", "alert",
            "blacklist", "minions", "set", "pos", "profit", "refresh", "reload"
    };
    private static final String[] SORTS = {"score", "margin", "percent", "volume"};
    private static final String[] SOURCES = {"fakepixel", "hybrid", "api"};
    private static final String[] SET_KEYS = {
            "qty", "budget", "tax", "delay", "scandelay", "minvol", "minprice",
            "maxspread", "spike", "ahprofit", "ahdisc", "speed", "minions", "timeout", "relist", "url"
    };

    @Override
    public String getCommandName() {
        return "skyprofit";
    }

    @Override
    public List<String> getCommandAliases() {
        return Arrays.asList("sp");
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/sp <help|gui|mode|source|scan|ahscan|open|orders|loot|fuel|soil|loop|claim|cancel|top|set|reload>";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 0;
    }

    @Override
    public boolean canCommandSenderUseCommand(ICommandSender sender) {
        return true;
    }

    @Override
    public List<String> addTabCompletionOptions(ICommandSender sender, String[] args, BlockPos pos) {
        if (args.length == 1) return getListOfStringsMatchingLastWord(args, SUBS);
        if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("sort")) return getListOfStringsMatchingLastWord(args, SORTS);
            if (sub.equals("source")) return getListOfStringsMatchingLastWord(args, SOURCES);
            if (sub.equals("fuel")) return getListOfStringsMatchingLastWord(args, MinionCalc.FUEL_KEYS);
            if (sub.equals("set")) return getListOfStringsMatchingLastWord(args, SET_KEYS);
            if (sub.equals("blacklist")) return getListOfStringsMatchingLastWord(args, "add", "remove", "list");
            if (sub.equals("orders")) return getListOfStringsMatchingLastWord(args, "list", "clear");
            if (sub.equals("loot")) return getListOfStringsMatchingLastWord(args, "reset");
            if (sub.equals("minions")) return getListOfStringsMatchingLastWord(args, "reset");
            if (sub.equals("profit")) return getListOfStringsMatchingLastWord(args, "reset");
            if (sub.equals("alert")) return getListOfStringsMatchingLastWord(args, "off", "5000", "10000");
        }
        return null;
    }

    private void say(String msg) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer != null) {
            mc.thePlayer.addChatMessage(new ChatComponentText("\u00a76[SkyProfit] \u00a7f" + msg));
        }
    }

    private void sayClickable(String msg, String runCmd, String hoverText) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null) return;
        ChatComponentText comp = new ChatComponentText("\u00a76[SkyProfit] \u00a7f" + msg);
        comp.getChatStyle().setChatClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, runCmd));
        comp.getChatStyle().setChatHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new ChatComponentText(hoverText)));
        mc.thePlayer.addChatMessage(comp);
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            say("\u00a7eSkyProfit v6.3 (Fakepixel Verified) Commands:");
            say("\u00a77/sp scan | ahscan [pages] \u00a7f- Auto-scan Fakepixel /bz or /ah");
            say("\u00a77/sp source <fakepixel|hybrid|api> \u00a7f- Switch price data source");
            say("\u00a77/sp mode \u00a7f- Cycle METHODS/BAZAAR/AH/CRAFT/NPC/MINION/LOOT/INV");
            say("\u00a77/sp open | select <1..N> | orders [clear] | loot [reset]");
            say("\u00a77/sp fuel <none|elava|magma|plasma|wheel|flesh|catalyst|hypercat> | soil | pursefilter");
            say("\u00a77/sp ahtax <price> | calc <buy> <sell> [qty] \u00a7f- Tax & flip calculators");
            say("\u00a77/sp status | gui | loop | claim | cancel | antiafk");
            say("\u00a77/sp search <item> | top [n] | sort <score|margin|percent|volume>");
            say("\u00a77/sp set <qty|budget|tax|delay|scandelay|spike|ahprofit|ahdisc|speed|minions|url> <val>");
            return;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        Config c = SkyProfit.config;

        if (sub.equals("status")) {
            say("\u00a7e--- SkyProfit v6.3 Live Diagnostics ---");
            say("Source: \u00a7a" + c.dataSource.toUpperCase(Locale.ROOT)
                    + " \u00a77| Mode: \u00a7e" + SkyProfit.mode.name()
                    + " \u00a77| PurseFilter: " + (c.purseFilterEnabled ? "\u00a7aON" : "\u00a77OFF"));
            say("Bazaar: \u00a7a" + SkyProfit.bazaar.getProducts().size() + " items"
                    + " \u00a77(" + SkyProfit.bazaar.getFlips().size() + " flips, "
                    + SkyProfit.bazaar.getCraftFlips().size() + " craft, "
                    + SkyProfit.bazaar.getNpcFlips().size() + " NPC)");
            say("AH Sniper: \u00a7a" + SkyProfit.ahScanner.getTrackedItemCount() + " items"
                    + " \u00a77(" + SkyProfit.ahScanner.getSnipes().size() + " snipes)"
                    + " \u00a77| Orders: \u00a7e" + SkyProfit.orderWatcher.getActiveOrderCount()
                    + " \u00a77(" + SkyProfit.orderWatcher.getUndercutCount() + " undercut)");
            say("Scoreboard Purse: " + (SkyProfit.scoreboard.hasPurse()
                    ? "\u00a7aOK (" + Overlay.fmt(SkyProfit.scoreboard.currentPurse) + ")"
                    : "\u00a7cNot detected yet (wait 1s in SkyBlock)"));
            say("Reflection: Gui=" + (GuiOverlay.isGuiReflectionOk() ? "\u00a7aOK" : "\u00a7eFallback")
                    + " \u00a7f| Sign=" + (AutoTrader.isSignReflectionOk() ? "\u00a7aOK" : "\u00a7cFAIL")
                    + " \u00a7f| Macro=" + (c.autoTradeEnabled ? "\u00a7aON" : "\u00a77OFF"));
            if (SkyProfit.bazaar.getLastError() != null) {
                say("\u00a7cLast API Error: " + SkyProfit.bazaar.getLastError());
            }
        } else if (sub.equals("gui")) {
            SkyProfit.openGuiNextTick = true;
        } else if (sub.equals("mode")) {
            SkyProfit.toggleMode();
            say("Mode switched to \u00a7a" + SkyProfit.mode.name());
        } else if (sub.equals("open")) {
            SkyProfit.quickOpenSelected();
        } else if (sub.equals("select") && args.length >= 2) {
            try {
                int idx = Math.max(1, Integer.parseInt(args[1])) - 1;
                SkyProfit.selected = idx;
                say("Selected flip #" + (idx + 1));
            } catch (Exception ex) {
                say("Usage: /sp select <number>");
            }
        } else if (sub.equals("pursefilter")) {
            c.purseFilterEnabled = !c.purseFilterEnabled;
            c.save();
            SkyProfit.bazaar.recompute();
            say("Purse-Aware Flip Filter: " + (c.purseFilterEnabled ? "\u00a7aON" : "\u00a7cOFF"));
        } else if (sub.equals("ahtax") && args.length >= 2) {
            double price = FakepixelScanner.parseCompactNumber(args[1]);
            if (price <= 0) {
                say("Usage: /sp ahtax <sellPrice> (e.g. /sp ahtax 15m)");
                return;
            }
            double tax = AhScanner.calculateAhTax(price);
            double net = price - tax;
            double pct = tax / price * 100.0;
            say("AH Tax on \u00a7e" + Overlay.fmt(price) + "\u00a7f: \u00a7c-" + Overlay.fmt(tax)
                    + " \u00a77(" + String.format(Locale.ROOT, "%.1f", pct) + "%) \u00a7f-> Net: \u00a7a" + Overlay.fmt(net));
        } else if (sub.equals("calc") && args.length >= 3) {
            double buy = FakepixelScanner.parseCompactNumber(args[1]);
            double sell = FakepixelScanner.parseCompactNumber(args[2]);
            int qty = 1;
            if (args.length >= 4) {
                try { qty = Math.max(1, Integer.parseInt(args[3])); } catch (Exception ignored) { }
            }
            if (buy <= 0 || sell <= 0) {
                say("Usage: /sp calc <buyPrice> <sellPrice> [qty]");
                return;
            }
            double keep = 1.0 - c.taxPercent / 100.0;
            double netPer = sell * keep - buy;
            double totalNet = netPer * qty;
            double roi = netPer / buy * 100.0;
            String col = totalNet >= 0 ? "\u00a7a+" : "\u00a7c";
            say("Flip Calc (" + qty + "x @ " + c.taxPercent + "% tax): " + col + Overlay.fmt(totalNet)
                    + " \u00a77(" + String.format(Locale.ROOT, "%.1f", roi) + "% ROI, " + col + Overlay.fmt(netPer) + "/u\u00a77)");
        } else if (sub.equals("source") && args.length >= 2) {
            String src = args[1].toLowerCase(Locale.ROOT);
            if (!src.equals("fakepixel") && !src.equals("hybrid") && !src.equals("api")) {
                say("Use: /sp source <fakepixel|hybrid|api>");
                return;
            }
            c.dataSource = src;
            c.save();
            SkyProfit.bazaar.recompute();
            if (!src.equals("fakepixel")) SkyProfit.bazaar.refreshNow();
            say("Price data source set to \u00a7a" + src.toUpperCase(Locale.ROOT));
        } else if (sub.equals("scan")) {
            SkyProfit.fpScanner.startAutoScan();
        } else if (sub.equals("ahscan")) {
            int pages = c.ahAutoScanPages;
            if (args.length >= 2) {
                try { pages = Math.max(1, Math.min(50, Integer.parseInt(args[1]))); } catch (Exception ignored) { }
            }
            SkyProfit.ahScanner.startAutoScan(pages);
        } else if (sub.equals("orders")) {
            if (args.length >= 2 && args[1].equalsIgnoreCase("clear")) {
                SkyProfit.orderWatcher.clear();
                say("Cleared tracked active Bazaar orders.");
            } else {
                List<OrderWatcher.ActiveOrder> list = SkyProfit.orderWatcher.getOrders();
                if (list.isEmpty()) {
                    say("No active orders tracked yet. Open Manage Orders in /bz to sync.");
                } else {
                    say("Tracked Orders (" + list.size() + "):");
                    for (OrderWatcher.ActiveOrder o : list) {
                        String st = o.undercut ? "\u00a7c[UNDERCUT!]" : "\u00a7a[TOP]";
                        sayClickable((o.isBuy ? "\u00a7aBUY " : "\u00a7eSELL ") + "\u00a7f" + o.name
                                + " \u00a77@ " + Overlay.fmt(o.unitPrice) + " " + st,
                                "/bz " + o.name, "\u00a7aClick to open /bz " + o.name);
                    }
                }
            }
        } else if (sub.equals("loot")) {
            if (args.length >= 2 && args[1].equalsIgnoreCase("reset")) {
                SkyProfit.lootTracker.reset();
                say("Farming/Mining loot tracker reset.");
            } else {
                say("Loot Total: \u00a7a+" + Overlay.fmt(SkyProfit.lootTracker.totalCoins)
                        + " \u00a77(" + Overlay.fmt(SkyProfit.lootTracker.getCoinsPerHour()) + "/h, "
                        + SkyProfit.lootTracker.totalItems + " items)");
            }
        } else if (sub.equals("fuel") && args.length >= 2) {
            String f = args[1].toLowerCase(Locale.ROOT);
            boolean ok = false;
            for (String k : MinionCalc.FUEL_KEYS) {
                if (k.equals(f)) { ok = true; break; }
            }
            if (!ok) {
                say("Valid fuels: none | elava | magma | plasma | wheel | flesh | catalyst | hypercat");
                return;
            }
            c.minionFuel = f;
            c.save();
            say("Minion fuel set to \u00a7a" + MinionCalc.getFuelLabel(f));
        } else if (sub.equals("soil")) {
            c.corruptSoil = !c.corruptSoil;
            c.save();
            say("Minion Corrupt Soil: " + (c.corruptSoil ? "\u00a7aON" : "\u00a7cOFF"));
        } else if (sub.equals("clearcache")) {
            SkyProfit.bazaar.clearFakepixelCache();
            SkyProfit.ahScanner.clearCache();
            SkyProfit.orderWatcher.clear();
            say("Cleared local Fakepixel Bazaar, AH & Order caches.");
        } else if (sub.equals("dumpgui")) {
            SkyProfit.fpScanner.dumpCurrentGui();
        } else if (sub.equals("antiafk")) {
            c.antiAfkEnabled = !c.antiAfkEnabled;
            c.save();
            say("Anti-AFK Pulse: " + (c.antiAfkEnabled ? "\u00a7aON" : "\u00a7cOFF"));
        } else if (sub.equals("loop")) {
            c.autoLoopEnabled = !c.autoLoopEnabled;
            if (c.autoLoopEnabled) c.autoTradeEnabled = true;
            else SkyProfit.trader.cancel();
            c.save();
            say("Auto-Flip Loop: " + (c.autoLoopEnabled ? "\u00a7aON" : "\u00a7cOFF"));
        } else if (sub.equals("claim")) {
            SkyProfit.trader.claimOrders();
        } else if (sub.equals("cancel")) {
            SkyProfit.stopAllAutomation();
            say("Stopped all running scans, macros, and auto-loop.");
        } else if (sub.equals("sort") && args.length >= 2) {
            String target = args[1].toLowerCase(Locale.ROOT);
            boolean valid = false;
            for (String s : SORTS) {
                if (s.equals(target)) { valid = true; break; }
            }
            if (!valid) {
                say("Invalid sort. Use: score | margin | percent | volume");
                return;
            }
            c.sortBy = target;
            c.save();
            SkyProfit.bazaar.recompute();
            say("Sort set to \u00a7a" + c.sortBy);
        } else if (sub.equals("set") && args.length >= 3) {
            handleSet(c, args[1].toLowerCase(Locale.ROOT), args[2]);
        } else if (sub.equals("search") && args.length >= 2) {
            StringBuilder q = new StringBuilder();
            for (int i = 1; i < args.length; i++) {
                if (i > 1) q.append(' ');
                q.append(args[i]);
            }
            String needle = q.toString().toLowerCase(Locale.ROOT);
            int shown = 0;
            for (Map.Entry<String, BazaarApi.Product> en : SkyProfit.bazaar.getProducts().entrySet()) {
                BazaarApi.Product p = en.getValue();
                String pretty = p.displayName != null ? p.displayName : BazaarApi.prettyName(en.getKey());
                if (en.getKey().toLowerCase(Locale.ROOT).contains(needle) || pretty.toLowerCase(Locale.ROOT).contains(needle)) {
                    double npc = BazaarApi.getNpcPrice(en.getKey());
                    String npcStr = npc > 0 ? " \u00a7fNPC: \u00a7b" + Overlay.fmt(npc) : "";
                    sayClickable("\u00a7e" + pretty + " \u00a77(" + en.getKey() + ") \u00a7fBuy: \u00a7a" + Overlay.fmt(p.instantBuy)
                            + " \u00a7fSell: \u00a7c" + Overlay.fmt(p.instantSell) + npcStr,
                            "/bz " + pretty, "\u00a7aClick to open /bz " + pretty);
                    if (++shown >= 5) break;
                }
            }
            if (shown == 0) say("No item matched \"" + q + "\". Run /sp scan to capture Fakepixel /bz prices.");
        } else if (sub.equals("top")) {
            int n = 5;
            if (args.length >= 2) {
                try { n = Math.max(1, Math.min(15, Integer.parseInt(args[1]))); } catch (Exception ignored) { }
            }
            List<BazaarApi.Flip> flips = SkyProfit.bazaar.getFlips();
            int limit = Math.min(n, flips.size());
            say("Top " + limit + " Flips (" + c.dataSource.toUpperCase(Locale.ROOT) + ") \u00a77[Click any to open /bz]:");
            for (int i = 0; i < limit; i++) {
                BazaarApi.Flip f = flips.get(i);
                String warn = f.isSpike ? " \u00a7c[SPIKE]" : "";
                sayClickable("\u00a7e" + (i + 1) + ". \u00a7f" + f.name + " \u00a7a+" + Overlay.fmt(f.net)
                        + " \u00a77(" + String.format(Locale.ROOT, "%.1f", f.pct) + "%)" + warn,
                        "/bz " + f.name, "\u00a7aClick to open /bz " + f.name);
            }
        } else if (sub.equals("alert") && args.length >= 2) {
            if (args[1].equalsIgnoreCase("off")) {
                c.alertEnabled = false;
                c.save();
                say("Flip sniper alerts \u00a7cOFF");
            } else {
                try {
                    c.alertMinProfit = Double.parseDouble(args[1]);
                    c.alertEnabled = true;
                    c.save();
                    say("Flip sniper alert enabled for profit >= \u00a7a" + Overlay.fmt(c.alertMinProfit));
                } catch (Exception ex) {
                    say("Usage: /sp alert <minProfit|off>");
                }
            }
        } else if (sub.equals("blacklist")) {
            if (args.length >= 2 && args[1].equalsIgnoreCase("list")) {
                say("Blacklisted: " + (c.blacklist.isEmpty() ? "(none)" : c.blacklist.toString()));
            } else if (args.length >= 3 && args[1].equalsIgnoreCase("add")) {
                String id = args[2].toUpperCase(Locale.ROOT);
                if (!c.blacklist.contains(id)) c.blacklist.add(id);
                c.save();
                SkyProfit.bazaar.recompute();
                say("Blacklisted \u00a7c" + id);
            } else if (args.length >= 3 && args[1].equalsIgnoreCase("remove")) {
                String id = args[2].toUpperCase(Locale.ROOT);
                c.blacklist.remove(id);
                c.save();
                SkyProfit.bazaar.recompute();
                say("Removed \u00a7a" + id + " \u00a7ffrom blacklist.");
            } else {
                say("Usage: /sp blacklist <add|remove|list> [PRODUCT_ID]");
            }
        } else if (sub.equals("minions") && args.length >= 2 && args[1].equalsIgnoreCase("reset")) {
            SkyProfit.minions.resetToDefaults();
            say("Restored full 30 minion presets in config/skyprofit_minions.json.");
        } else if (sub.equals("pos") && args.length >= 3) {
            try {
                c.overlayX = Math.max(0, Integer.parseInt(args[1]));
                c.overlayY = Math.max(0, Integer.parseInt(args[2]));
                c.save();
                say("HUD moved to (" + c.overlayX + ", " + c.overlayY + ")");
            } catch (Exception ex) {
                say("Invalid coordinates.");
            }
        } else if (sub.equals("profit")) {
            if (args.length >= 2 && args[1].equalsIgnoreCase("reset")) {
                SkyProfit.tracker.reset();
                SkyProfit.scoreboard.reset();
                SkyProfit.lootTracker.reset();
                say("All session profit, purse & loot trackers reset.");
            } else {
                if (SkyProfit.scoreboard.hasPurse()) {
                    say("Purse Delta: \u00a7e" + Overlay.fmt(SkyProfit.scoreboard.getPurseDelta())
                            + " \u00a77(" + Overlay.fmt(SkyProfit.scoreboard.getPursePerHour()) + "/h)");
                }
                say("Loot Gained: \u00a7a+" + Overlay.fmt(SkyProfit.lootTracker.totalCoins)
                        + " \u00a77(" + Overlay.fmt(SkyProfit.lootTracker.getCoinsPerHour()) + "/h)");
                say("Chat Spent: \u00a7c" + Overlay.fmt(SkyProfit.tracker.spent)
                        + " \u00a7fEarned: \u00a7a" + Overlay.fmt(SkyProfit.tracker.earned)
                        + " \u00a7fNet: \u00a7e" + Overlay.fmt(SkyProfit.tracker.getNetProfit()));
            }
        } else if (sub.equals("refresh")) {
            SkyProfit.bazaar.refreshNow();
            say("Refreshing Bazaar data...");
        } else if (sub.equals("reload")) {
            c.reload();
            SkyProfit.minions.reload();
            SkyProfit.bazaar.rescheduleIfNeeded();
            SkyProfit.bazaar.recompute();
            say("Reloaded config and minions.json.");
        } else {
            say("Unknown subcommand. Run \u00a7e/sp help");
        }
    }

    private void handleSet(Config c, String key, String val) {
        try {
            if (key.equals("qty")) c.orderQuantity = Math.max(1, Integer.parseInt(val));
            else if (key.equals("budget")) c.maxCoinsPerOrder = Math.max(100, Double.parseDouble(val));
            else if (key.equals("tax")) c.taxPercent = Double.parseDouble(val);
            else if (key.equals("delay")) c.clickDelayMs = Math.max(100, Integer.parseInt(val));
            else if (key.equals("scandelay")) c.scanDelayMs = Math.max(150, Integer.parseInt(val));
            else if (key.equals("minvol")) c.minHourlyVolume = Math.max(0, Double.parseDouble(val));
            else if (key.equals("minprice")) c.minBuyPrice = Math.max(0, Double.parseDouble(val));
            else if (key.equals("maxspread")) c.maxSpreadPercent = Math.max(0, Double.parseDouble(val));
            else if (key.equals("spike")) c.spikeThresholdPercent = Math.max(5, Double.parseDouble(val));
            else if (key.equals("ahprofit")) c.ahMinProfit = Math.max(0, Double.parseDouble(val));
            else if (key.equals("ahdisc")) c.ahMinDiscountPercent = Math.max(1, Double.parseDouble(val));
            else if (key.equals("speed")) c.speedBonusPercent = Math.max(0, Double.parseDouble(val));
            else if (key.equals("minions")) c.minionCount = Math.max(1, Math.min(31, Integer.parseInt(val)));
            else if (key.equals("timeout")) c.loopOrderTimeoutSec = Math.max(30, Integer.parseInt(val));
            else if (key.equals("relist")) c.autoRelistOnTimeout = Boolean.parseBoolean(val);
            else if (key.equals("url")) {
                c.bazaarUrl = val;
                c.sanitize();
                c.save();
                SkyProfit.bazaar.refreshNow();
                say("Updated bazaarUrl to \u00a7b" + val);
                return;
            } else {
                say("Unknown setting \"" + key + "\".");
                return;
            }
            c.sanitize();
            c.save();
            SkyProfit.bazaar.recompute();
            say("Set \u00a7e" + key + " \u00a7f= \u00a7a" + val);
        } catch (Exception ex) {
            say("Invalid value \"" + val + "\" for " + key);
        }
    }
}
