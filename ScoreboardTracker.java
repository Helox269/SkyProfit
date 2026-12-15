package com.example.skyprofit;

import net.minecraft.client.Minecraft;
import net.minecraft.scoreboard.Score;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.util.EnumChatFormatting;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.Collection;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads Fakepixel/SkyBlock sidebar Purse balance and resets cleanly on disconnect. */
public class ScoreboardTracker {
    private static final Pattern PURSE_RE = Pattern.compile(
            "(?:purse|piggy|coins)\\s*:\\s*([0-9,]+(?:\\.[0-9]+)?[kmb]?)",
            Pattern.CASE_INSENSITIVE
    );

    private int tickCounter = 0;
    public volatile double currentPurse = -1;
    public volatile double startPurse = -1;
    public volatile long sessionStart = System.currentTimeMillis();

    public void reset() {
        startPurse = currentPurse;
        sessionStart = System.currentTimeMillis();
    }

    public boolean hasPurse() {
        return currentPurse >= 0 && startPurse >= 0;
    }

    public double getPurseDelta() {
        if (!hasPurse()) return 0;
        return currentPurse - startPurse;
    }

    public double getPursePerHour() {
        if (!hasPurse()) return 0;
        double hours = (System.currentTimeMillis() - sessionStart) / 3600000.0;
        if (hours < 0.002) return getPurseDelta();
        return getPurseDelta() / hours;
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld == null || mc.thePlayer == null) {
            // Reset cleanly on disconnect so switching servers/profiles never leaks old purse balances
            currentPurse = -1;
            startPurse = -1;
            return;
        }
        if (++tickCounter < 20) return;
        tickCounter = 0;

        Scoreboard sb = mc.theWorld.getScoreboard();
        if (sb == null) return;
        ScoreObjective obj = sb.getObjectiveInDisplaySlot(1);
        if (obj == null) return;

        Collection<Score> scores = sb.getSortedScores(obj);
        if (scores == null) return;

        for (Score sc : scores) {
            if (sc == null || sc.getPlayerName() == null || sc.getPlayerName().startsWith("#")) continue;
            ScorePlayerTeam team = sb.getPlayersTeam(sc.getPlayerName());
            String line = ScorePlayerTeam.formatPlayerName(team, sc.getPlayerName());
            String clean = EnumChatFormatting.getTextWithoutFormattingCodes(line);
            if (clean == null) continue;
            clean = clean.replaceAll("[^\\x20-\\x7E]", "").trim();
            Matcher m = PURSE_RE.matcher(clean);
            if (m.find()) {
                double val = FakepixelScanner.parseCompactNumber(m.group(1));
                if (val >= 0) {
                    currentPurse = val;
                    if (startPurse < 0) {
                        startPurse = val;
                        sessionStart = System.currentTimeMillis();
                    }
                }
                return;
            }
        }
    }
}
