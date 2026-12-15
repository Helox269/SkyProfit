package com.example.skyprofit;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Minion profit calculator with live Fakepixel/Bazaar prices, NPC price floor,
 * Fuel Presets (ELava, Magma, Plasma, Hamster Wheel, Foul Flesh, Catalyst, Hyper Catalyst),
 * Diamond Spreading, and Corrupt Soil (Corrupted Fragment + Sulphur for mob minions).
 */
public class MinionCalc {

    public static final String[] FUEL_KEYS = {
            "none", "elava", "magma", "plasma", "wheel", "flesh", "catalyst", "hypercat"
    };

    public static class Result {
        public String name;
        public int tier;
        public double itemsPerHour;
        public double coinsPerHour;
        public double coinsPerDay;
    }

    private static class Drop {
        String item;
        double amount;
        String compactTo;
        double ratio;
    }

    private static class Minion {
        String name;
        int tier;
        boolean isMob;
        double secondsPerAction;
        List<Drop> drops = new ArrayList<Drop>();
    }

    private final File file;
    private final List<Minion> minions = new ArrayList<Minion>();
    private String error = null;

    public MinionCalc(File configDir) {
        this.file = new File(configDir, "skyprofit_minions.json");
        reload();
    }

    public String getError() { return error; }

    public static double getFuelSpeedPercent(String fuel) {
        if (fuel == null) return 0;
        String f = fuel.toLowerCase(Locale.ROOT);
        if (f.equals("elava")) return 25.0;
        if (f.equals("magma")) return 30.0;
        if (f.equals("plasma")) return 35.0;
        if (f.equals("wheel")) return 50.0;
        if (f.equals("flesh")) return 90.0;
        return 0;
    }

    public static double getFuelDropMultiplier(String fuel) {
        if (fuel == null) return 1.0;
        String f = fuel.toLowerCase(Locale.ROOT);
        if (f.equals("catalyst")) return 3.0;
        if (f.equals("hypercat")) return 4.0;
        return 1.0;
    }

    public static String getFuelLabel(String fuel) {
        if (fuel == null) return "None";
        String f = fuel.toLowerCase(Locale.ROOT);
        if (f.equals("elava")) return "E.Lava +25%";
        if (f.equals("magma")) return "Magma +30%";
        if (f.equals("plasma")) return "Plasma +35%";
        if (f.equals("wheel")) return "Wheel +50%";
        if (f.equals("flesh")) return "Flesh +90%";
        if (f.equals("catalyst")) return "Catalyst x3";
        if (f.equals("hypercat")) return "HyperCat x4";
        return "None";
    }

    private static boolean isKnownMobMinion(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.ROOT);
        return n.contains("slime") || n.contains("sheep") || n.contains("tarantula")
                || n.contains("blaze") || n.contains("magma") || n.contains("cow")
                || n.contains("chicken") || n.contains("enderman") || n.contains("zombie")
                || n.contains("skeleton") || n.contains("spider") || n.contains("creeper")
                || n.contains("ghast") || n.contains("pig") || n.contains("rabbit")
                || n.contains("revenant") || n.contains("voidling") || n.contains("inferno");
    }

    public void resetToDefaults() {
        try {
            copyDefault();
            reload();
        } catch (Exception e) {
            error = "reset failed: " + e.getMessage();
        }
    }

    public void reload() {
        minions.clear();
        error = null;
        try {
            if (!file.exists()) copyDefault();
            Reader r = new FileReader(file);
            JsonObject root;
            try {
                root = new JsonParser().parse(r).getAsJsonObject();
            } finally {
                r.close();
            }
            JsonArray arr = root.getAsJsonArray("minions");
            for (JsonElement e : arr) {
                JsonObject o = e.getAsJsonObject();
                Minion m = new Minion();
                m.name = o.get("name").getAsString();
                m.tier = o.has("tier") ? o.get("tier").getAsInt() : 0;
                m.isMob = o.has("mob") ? o.get("mob").getAsBoolean() : isKnownMobMinion(m.name);
                m.secondsPerAction = o.get("secondsPerAction").getAsDouble();
                for (JsonElement de : o.getAsJsonArray("drops")) {
                    JsonObject d = de.getAsJsonObject();
                    Drop dr = new Drop();
                    dr.item = d.get("item").getAsString();
                    dr.amount = d.has("amount") ? d.get("amount").getAsDouble() : 1;
                    dr.compactTo = d.has("compactTo") ? d.get("compactTo").getAsString() : null;
                    dr.ratio = d.has("ratio") ? Math.max(1.0, d.get("ratio").getAsDouble()) : 160.0;
                    m.drops.add(dr);
                }
                minions.add(m);
            }
        } catch (Exception e) {
            error = "minions.json: " + e.getMessage();
        }
    }

    private void copyDefault() throws Exception {
        InputStream in = MinionCalc.class.getResourceAsStream("/assets/skyprofit/minions.json");
        if (in == null) throw new Exception("default minions.json missing from jar");
        OutputStream out = new FileOutputStream(file);
        try {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } finally {
            in.close();
            out.close();
        }
    }

    private double sellValue(BazaarApi.Product p, Config c) {
        double keep = 1.0 - c.taxPercent / 100.0;
        double base = c.sellWithOrders ? Math.max(0, p.instantBuy - 0.1) : p.instantSell;
        double bzVal = base * keep;
        double npcVal = BazaarApi.getNpcPrice(p.id);
        return Math.max(bzVal, npcVal);
    }

    public List<Result> compute(Map<String, BazaarApi.Product> prices, Config c) {
        List<Result> out = new ArrayList<Result>();
        double totalSpeedPct = c.speedBonusPercent + getFuelSpeedPercent(c.minionFuel);
        double speedMult = 1.0 + totalSpeedPct / 100.0;
        double dropMult = getFuelDropMultiplier(c.minionFuel);

        double diamondVal = 8.0;
        BazaarApi.Product dProd = prices.get("ENCHANTED_DIAMOND");
        if (dProd != null) {
            diamondVal = Math.max(diamondVal, sellValue(dProd, c) / 160.0);
        }

        double sulphurVal = 10.0;
        BazaarApi.Product sProd = prices.get("ENCHANTED_SULPHUR");
        if (sProd != null) {
            sulphurVal = Math.max(sulphurVal, sellValue(sProd, c) / 160.0);
        }

        for (Minion m : minions) {
            if (m.secondsPerAction <= 0) continue;
            double harvestsPerHour = (3600.0 / (m.secondsPerAction / speedMult) / 2.0) * dropMult;
            double items = 0, coins = 0;
            boolean missing = false;
            for (Drop d : m.drops) {
                BazaarApi.Product base = prices.get(d.item);
                double perItem = base != null ? sellValue(base, c) : BazaarApi.getNpcPrice(d.item);
                if (c.valueCompacted && d.compactTo != null && d.ratio > 0) {
                    BazaarApi.Product ench = prices.get(d.compactTo);
                    double enchUnit = ench != null ? sellValue(ench, c) / d.ratio : BazaarApi.getNpcPrice(d.compactTo) / d.ratio;
                    perItem = Math.max(perItem, enchUnit);
                }
                if (perItem <= 0) { missing = true; continue; }
                double generated = d.amount * harvestsPerHour;
                items += generated;
                coins += generated * perItem;
            }
            if (missing && coins <= 0) continue;
            if (c.diamondSpreading) {
                coins += (items * 0.1) * diamondVal;
            }
            if (c.corruptSoil && m.isMob) {
                // Corrupt Soil adds 1 Corrupted Fragment (20 NPC) + 1 Sulphur per mob kill
                coins += harvestsPerHour * (20.0 + sulphurVal);
            }
            Result r = new Result();
            r.name = m.name;
            r.tier = m.tier;
            r.itemsPerHour = items * c.minionCount;
            r.coinsPerHour = coins * c.minionCount;
            r.coinsPerDay = r.coinsPerHour * 24.0;
            out.add(r);
        }
        Collections.sort(out, new Comparator<Result>() {
            public int compare(Result a, Result b) {
                return Double.compare(b.coinsPerHour, a.coinsPerHour);
            }
        });
        return out;
    }
}
