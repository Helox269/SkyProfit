package com.example.skyprofit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Settings, stored in config/skyprofit.json. */
public class Config {
    // ---- data source (fakepixel | hybrid | api) ----
    public String dataSource = "fakepixel";
    public String bazaarUrl = "https://api.hypixel.net/v2/skyblock/bazaar";
    public int refreshSeconds = 20;
    public double taxPercent = 1.25;

    // ---- bazaar filters / ranking ----
    public double minHourlyVolume = 300;
    public double minBuyPrice = 10;
    public double maxSpreadPercent = 250.0;
    public double spikeThresholdPercent = 40.0; // flags sudden >40% manipulation jumps
    public double volumeCap = 2000;
    public String sortBy = "score"; // score | margin | percent | volume
    public int topN = 8;
    public List<String> blacklist = new ArrayList<String>();

    // ---- Fakepixel scanners, watchers & helpers ----
    public int scanDelayMs = 450;
    public boolean ahSniperEnabled = true;
    public boolean ahHighlightEnabled = true;
    public boolean ahSoundAlert = true;
    public double ahMinProfit = 50000.0;
    public double ahMinDiscountPercent = 15.0;
    public int ahAutoScanPages = 10;
    public boolean orderWatcherEnabled = true;
    public boolean lootTrackerEnabled = true;
    public boolean experimentSolverEnabled = true;
    public boolean npcSlotHighlightEnabled = true;
    public boolean useScoreboardPurse = true;
    public boolean purseFilterEnabled = false;
    public boolean antiAfkEnabled = false;
    public int antiAfkIntervalSec = 45;

    // ---- overlay & tooltips ----
    public boolean overlayEnabled = true;
    public int overlayX = 6;
    public int overlayY = 6;
    public boolean showSessionProfit = true;
    public boolean compactMode = false;
    public boolean chestPanelEnabled = true;
    public boolean tooltipPricesEnabled = true;
    public boolean tooltipFlipStats = true;
    public boolean showChestValue = true;

    // ---- sniper alerts ----
    public boolean alertEnabled = true;
    public double alertMinProfit = 5000.0;
    public double alertMinPercent = 15.0;
    public boolean alertSound = true;

    // ---- minion calculator ----
    public boolean sellWithOrders = true;
    public int minionCount = 1;
    public double speedBonusPercent = 0; // extra speed (Beacon, Flycatcher, Mithril Infusion)
    public String minionFuel = "elava";  // none | elava | magma | plasma | wheel | flesh | catalyst | hypercat
    public boolean valueCompacted = true;
    public boolean diamondSpreading = true;
    public boolean corruptSoil = true;
    public boolean showDailyMinionProfit = true;

    // ---- auto trade & continuous auto-flip loop ----
    public boolean autoTradeEnabled = false;
    public boolean autoLoopEnabled = false;
    public int loopCooldownMs = 2500;
    public int loopOrderTimeoutSec = 180;
    public boolean autoRelistOnTimeout = false;
    public double maxSessionSpend = 5000000;
    public int clickDelayMs = 400;
    public int stepTimeoutMs = 6000;
    public int orderQuantity = 64;
    public double maxCoinsPerOrder = 500000;
    public boolean skipSearchClick = false;
    public String labelBuyOrder = "Create Buy Order|Buy Order|Setup Buy Order";
    public String labelSellOffer = "Create Sell Offer|Sell Offer|Setup Sell Offer";
    public String labelCustomAmount = "Custom Amount|Custom";
    public String labelBuyPrice = "Top Order +0.1|+0.1|Best Order|Same as Top Order";
    public String labelSellPrice = "Best Offer -0.1|-0.1|Top Offer|Same as Best Offer";
    public String labelConfirmBuy = "Buy Order|Confirm|Submit";
    public String labelConfirmSell = "Sell Offer|Confirm|Submit";
    public String labelManageOrders = "Manage Orders|Your Orders";
    public String labelClaimOrder = "Click to claim|Claim|Collect";
    public String labelCancelOrder = "Cancel Order|Cancel";

    private transient File file;

    public static Config load(File f) {
        Config c = null;
        if (f.exists()) {
            Reader r = null;
            try {
                r = new FileReader(f);
                c = new Gson().fromJson(r, Config.class);
            } catch (Exception ignored) {
            } finally {
                try { if (r != null) r.close(); } catch (Exception ignored) { }
            }
        }
        if (c == null) c = new Config();
        c.sanitize();
        c.file = f;
        c.save();
        return c;
    }

    public void sanitize() {
        if (dataSource == null || (!dataSource.equalsIgnoreCase("fakepixel")
                && !dataSource.equalsIgnoreCase("hybrid") && !dataSource.equalsIgnoreCase("api"))) {
            dataSource = "fakepixel";
        } else {
            dataSource = dataSource.toLowerCase(Locale.ROOT);
        }
        if (bazaarUrl == null || bazaarUrl.trim().isEmpty()) {
            bazaarUrl = "https://api.hypixel.net/v2/skyblock/bazaar";
        }
        if (blacklist == null) blacklist = new ArrayList<String>();
        if (refreshSeconds < 5) refreshSeconds = 5;
        if (taxPercent < 0) taxPercent = 0;
        if (taxPercent > 50) taxPercent = 50;
        if (spikeThresholdPercent < 5) spikeThresholdPercent = 5;
        if (topN < 1) topN = 1;
        if (topN > 20) topN = 20;
        if (minionCount < 1) minionCount = 1;
        if (minionCount > 31) minionCount = 31;
        if (minionFuel == null) minionFuel = "elava";
        minionFuel = minionFuel.toLowerCase(Locale.ROOT);
        if (clickDelayMs < 100) clickDelayMs = 100;
        if (scanDelayMs < 150) scanDelayMs = 150;
        if (stepTimeoutMs < 2000) stepTimeoutMs = 2000;
        if (loopOrderTimeoutSec < 30) loopOrderTimeoutSec = 30;
        if (orderQuantity < 1) orderQuantity = 1;
        if (ahAutoScanPages < 1) ahAutoScanPages = 1;
        if (ahAutoScanPages > 50) ahAutoScanPages = 50;
        if (antiAfkIntervalSec < 15) antiAfkIntervalSec = 15;
        if (sortBy == null) sortBy = "score";
        if (labelBuyOrder == null) labelBuyOrder = "Create Buy Order|Buy Order";
        if (labelSellOffer == null) labelSellOffer = "Create Sell Offer|Sell Offer";
        if (labelCustomAmount == null) labelCustomAmount = "Custom Amount|Custom";
        if (labelBuyPrice == null) labelBuyPrice = "Top Order +0.1|+0.1";
        if (labelSellPrice == null) labelSellPrice = "Best Offer -0.1|-0.1";
        if (labelConfirmBuy == null) labelConfirmBuy = "Buy Order|Confirm";
        if (labelConfirmSell == null) labelConfirmSell = "Sell Offer|Confirm";
        if (labelManageOrders == null) labelManageOrders = "Manage Orders|Your Orders";
        if (labelClaimOrder == null) labelClaimOrder = "Click to claim|Claim";
        if (labelCancelOrder == null) labelCancelOrder = "Cancel Order|Cancel";
    }

    public void reload() {
        if (file == null) return;
        Config loaded = load(file);
        this.dataSource = loaded.dataSource;
        this.bazaarUrl = loaded.bazaarUrl;
        this.refreshSeconds = loaded.refreshSeconds;
        this.taxPercent = loaded.taxPercent;
        this.minHourlyVolume = loaded.minHourlyVolume;
        this.minBuyPrice = loaded.minBuyPrice;
        this.maxSpreadPercent = loaded.maxSpreadPercent;
        this.spikeThresholdPercent = loaded.spikeThresholdPercent;
        this.volumeCap = loaded.volumeCap;
        this.sortBy = loaded.sortBy;
        this.topN = loaded.topN;
        this.blacklist = loaded.blacklist;
        this.scanDelayMs = loaded.scanDelayMs;
        this.ahSniperEnabled = loaded.ahSniperEnabled;
        this.ahHighlightEnabled = loaded.ahHighlightEnabled;
        this.ahSoundAlert = loaded.ahSoundAlert;
        this.ahMinProfit = loaded.ahMinProfit;
        this.ahMinDiscountPercent = loaded.ahMinDiscountPercent;
        this.ahAutoScanPages = loaded.ahAutoScanPages;
        this.orderWatcherEnabled = loaded.orderWatcherEnabled;
        this.lootTrackerEnabled = loaded.lootTrackerEnabled;
        this.experimentSolverEnabled = loaded.experimentSolverEnabled;
        this.npcSlotHighlightEnabled = loaded.npcSlotHighlightEnabled;
        this.useScoreboardPurse = loaded.useScoreboardPurse;
        this.purseFilterEnabled = loaded.purseFilterEnabled;
        this.antiAfkEnabled = loaded.antiAfkEnabled;
        this.antiAfkIntervalSec = loaded.antiAfkIntervalSec;
        this.overlayEnabled = loaded.overlayEnabled;
        this.overlayX = loaded.overlayX;
        this.overlayY = loaded.overlayY;
        this.showSessionProfit = loaded.showSessionProfit;
        this.compactMode = loaded.compactMode;
        this.chestPanelEnabled = loaded.chestPanelEnabled;
        this.tooltipPricesEnabled = loaded.tooltipPricesEnabled;
        this.tooltipFlipStats = loaded.tooltipFlipStats;
        this.showChestValue = loaded.showChestValue;
        this.alertEnabled = loaded.alertEnabled;
        this.alertMinProfit = loaded.alertMinProfit;
        this.alertMinPercent = loaded.alertMinPercent;
        this.alertSound = loaded.alertSound;
        this.sellWithOrders = loaded.sellWithOrders;
        this.minionCount = loaded.minionCount;
        this.speedBonusPercent = loaded.speedBonusPercent;
        this.minionFuel = loaded.minionFuel;
        this.valueCompacted = loaded.valueCompacted;
        this.diamondSpreading = loaded.diamondSpreading;
        this.corruptSoil = loaded.corruptSoil;
        this.showDailyMinionProfit = loaded.showDailyMinionProfit;
        this.autoTradeEnabled = loaded.autoTradeEnabled;
        this.autoLoopEnabled = loaded.autoLoopEnabled;
        this.loopCooldownMs = loaded.loopCooldownMs;
        this.loopOrderTimeoutSec = loaded.loopOrderTimeoutSec;
        this.autoRelistOnTimeout = loaded.autoRelistOnTimeout;
        this.maxSessionSpend = loaded.maxSessionSpend;
        this.clickDelayMs = loaded.clickDelayMs;
        this.stepTimeoutMs = loaded.stepTimeoutMs;
        this.orderQuantity = loaded.orderQuantity;
        this.maxCoinsPerOrder = loaded.maxCoinsPerOrder;
        this.skipSearchClick = loaded.skipSearchClick;
        this.labelBuyOrder = loaded.labelBuyOrder;
        this.labelSellOffer = loaded.labelSellOffer;
        this.labelCustomAmount = loaded.labelCustomAmount;
        this.labelBuyPrice = loaded.labelBuyPrice;
        this.labelSellPrice = loaded.labelSellPrice;
        this.labelConfirmBuy = loaded.labelConfirmBuy;
        this.labelConfirmSell = loaded.labelConfirmSell;
        this.labelManageOrders = loaded.labelManageOrders;
        this.labelClaimOrder = loaded.labelClaimOrder;
        this.labelCancelOrder = loaded.labelCancelOrder;
        this.sanitize();
    }

    public synchronized void save() {
        if (file == null) return;
        File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
        Writer w = null;
        try {
            w = new FileWriter(tmp);
            new GsonBuilder().setPrettyPrinting().create().toJson(this, w);
            w.flush();
            w.close();
            w = null;
            if (file.exists()) file.delete();
            tmp.renameTo(file);
        } catch (Exception ignored) {
            try { if (w != null) w.close(); } catch (Exception ignored2) { }
            try {
                Writer fw = new FileWriter(file);
                try { new GsonBuilder().setPrettyPrinting().create().toJson(this, fw); }
                finally { fw.close(); }
            } catch (Exception ignored3) { }
        }
    }
}
