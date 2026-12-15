package com.example.skyprofit;

import net.minecraft.util.EnumChatFormatting;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Tracks Fakepixel Bazaar & Auction House chat profits (no refund double-counting) and signals AutoTrader on fills. */
public class ChatTracker {
    private static final Pattern COINS_PATTERN = Pattern.compile(
            "([0-9,]+(?:\\.[0-9]+)?)\\s+coins",
            Pattern.CASE_INSENSITIVE
    );

    public volatile double spent = 0;
    public volatile double earned = 0;
    public volatile int ordersCompleted = 0;
    public volatile long sessionStart = System.currentTimeMillis();

    public void reset() {
        spent = 0;
        earned = 0;
        ordersCompleted = 0;
        sessionStart = System.currentTimeMillis();
    }

    public double getNetProfit() {
        return earned - spent;
    }

    public double getProfitPerHour() {
        double hours = (System.currentTimeMillis() - sessionStart) / 3600000.0;
        if (hours < 0.001) return getNetProfit();
        return getNetProfit() / hours;
    }

    @SubscribeEvent
    public void onChat(ClientChatReceivedEvent e) {
        if (e.type == 2 || e.message == null) return;
        String clean = EnumChatFormatting.getTextWithoutFormattingCodes(e.message.getUnformattedText());
        if (clean == null) return;

        String lower = clean.toLowerCase(Locale.ROOT);
        boolean isBz = clean.contains("[Bazaar]");
        boolean isAh = clean.contains("[Auction]") || lower.startsWith("you purchased ") || lower.startsWith("you collected ");

        if (!isBz && !isAh) return;

        if (isBz && lower.contains("was filled")) {
            if (SkyProfit.orderWatcher != null) SkyProfit.orderWatcher.onOrderChatUpdate(clean);
            if (lower.contains("buy order") && SkyProfit.trader != null) {
                SkyProfit.trader.onBuyOrderFilled();
            } else if (lower.contains("sell offer") && SkyProfit.trader != null) {
                SkyProfit.trader.onSellOfferFilled();
            }
            return;
        }
        if (isBz && (lower.contains("cancelled") || lower.contains("claimed")) && SkyProfit.orderWatcher != null) {
            SkyProfit.orderWatcher.onOrderChatUpdate(clean);
        }

        double val = extractCoins(clean);
        if (val <= 0) return;

        // Check refunds BEFORE earned so bid/order refunds don't count as profit
        if (lower.contains("refund")) {
            spent = Math.max(0, spent - val);
            return;
        }

        if (lower.contains("sold ") || lower.contains("from selling") || lower.contains("you collected ")) {
            earned += val;
            ordersCompleted++;
            return;
        }

        if ((lower.contains("bought ") && !lower.contains("claimed"))
                || lower.contains("buy order setup")
                || lower.startsWith("you purchased ")) {
            spent += val;
        }
    }

    private double extractCoins(String text) {
        Matcher m = COINS_PATTERN.matcher(text);
        if (m.find()) {
            try {
                return Double.parseDouble(m.group(1).replace(",", ""));
            } catch (Exception ignored) { }
        }
        return 0;
    }
}
