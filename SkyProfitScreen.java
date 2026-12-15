package com.example.skyprofit;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;

import java.io.IOException;
import java.util.Locale;

/** Interactive settings & click-to-drag HUD positioning screen for SkyProfit Fakepixel Pro. */
public class SkyProfitScreen extends GuiScreen {
    private static final String[] SORTS = {"score", "margin", "percent", "volume"};
    private static final String[] SOURCES = {"fakepixel", "hybrid", "api"};
    private GuiButton modeBtn, sourceBtn, sortBtn, overlayBtn, tradeBtn, loopBtn;
    private GuiButton ahBtn, expBtn, watchBtn, soilBtn, fuelBtn, afkBtn, dragBtn, purseBtn;
    private GuiButton minionLabelBtn, speedLabelBtn;
    private boolean draggingHud = false;
    private boolean activelyDragging = false;
    private int dragOffsetX = 0, dragOffsetY = 0;
    private int titleY = 8;

    @Override
    public void initGui() {
        int cx = width / 2;
        int totalH = 236;
        int y = Math.max(18, (height - totalH) / 2 + 6);
        titleY = Math.max(4, y - 13);

        buttonList.clear();
        buttonList.add(modeBtn = new GuiButton(0, cx - 105, y, 102, 18, ""));
        buttonList.add(sourceBtn = new GuiButton(1, cx + 3, y, 102, 18, ""));

        buttonList.add(sortBtn = new GuiButton(2, cx - 105, y + 20, 102, 18, ""));
        buttonList.add(overlayBtn = new GuiButton(3, cx + 3, y + 20, 102, 18, ""));

        buttonList.add(tradeBtn = new GuiButton(4, cx - 105, y + 40, 102, 18, ""));
        buttonList.add(loopBtn = new GuiButton(5, cx + 3, y + 40, 102, 18, ""));

        buttonList.add(ahBtn = new GuiButton(6, cx - 105, y + 60, 102, 18, ""));
        buttonList.add(expBtn = new GuiButton(7, cx + 3, y + 60, 102, 18, ""));

        buttonList.add(watchBtn = new GuiButton(8, cx - 105, y + 80, 102, 18, ""));
        buttonList.add(soilBtn = new GuiButton(9, cx + 3, y + 80, 102, 18, ""));

        buttonList.add(fuelBtn = new GuiButton(10, cx - 105, y + 100, 102, 18, ""));
        buttonList.add(afkBtn = new GuiButton(11, cx + 3, y + 100, 102, 18, ""));

        buttonList.add(new GuiButton(12, cx - 105, y + 120, 30, 18, "-"));
        buttonList.add(minionLabelBtn = new GuiButton(13, cx - 71, y + 120, 142, 18, ""));
        buttonList.add(new GuiButton(14, cx + 75, y + 120, 30, 18, "+"));

        buttonList.add(new GuiButton(15, cx - 105, y + 140, 30, 18, "-5%"));
        buttonList.add(speedLabelBtn = new GuiButton(16, cx - 71, y + 140, 142, 18, ""));
        buttonList.add(new GuiButton(17, cx + 75, y + 140, 30, 18, "+5%"));

        buttonList.add(new GuiButton(18, cx - 105, y + 162, 102, 18, "Scan /bz Now"));
        buttonList.add(new GuiButton(19, cx + 3, y + 162, 102, 18, "Scan /ah Now"));

        buttonList.add(dragBtn = new GuiButton(20, cx - 105, y + 182, 102, 18, ""));
        buttonList.add(new GuiButton(21, cx + 3, y + 182, 102, 18, "Reload Config"));

        buttonList.add(purseBtn = new GuiButton(23, cx - 105, y + 204, 102, 18, ""));
        buttonList.add(new GuiButton(22, cx + 3, y + 204, 102, 18, "Done"));

        minionLabelBtn.enabled = false;
        speedLabelBtn.enabled = false;
        updateLabels();
    }

    private void updateLabels() {
        Config c = SkyProfit.config;
        modeBtn.displayString = "Mode: " + SkyProfit.mode.name();
        sourceBtn.displayString = "Data: " + c.dataSource.toUpperCase(Locale.ROOT);
        sortBtn.displayString = "Sort: " + c.sortBy;
        overlayBtn.displayString = "HUD: " + (c.overlayEnabled ? "ON" : "OFF");
        tradeBtn.displayString = "Macro: " + (c.autoTradeEnabled ? "ON" : "OFF");
        loopBtn.displayString = "Auto-Loop: " + (c.autoLoopEnabled ? "ON" : "OFF");
        ahBtn.displayString = "AH Sniper: " + (c.ahSniperEnabled ? "ON" : "OFF");
        expBtn.displayString = "Exp Solver: " + (c.experimentSolverEnabled ? "ON" : "OFF");
        watchBtn.displayString = "Undercut: " + (c.orderWatcherEnabled ? "ON" : "OFF");
        soilBtn.displayString = "CorruptSoil: " + (c.corruptSoil ? "ON" : "OFF");
        fuelBtn.displayString = "Fuel: " + MinionCalc.getFuelLabel(c.minionFuel);
        afkBtn.displayString = "Anti-AFK: " + (c.antiAfkEnabled ? "ON" : "OFF");
        dragBtn.displayString = draggingHud ? "Dragging HUD..." : "Move HUD";
        purseBtn.displayString = "PurseFilter: " + (c.purseFilterEnabled ? "ON" : "OFF");
        minionLabelBtn.displayString = "Minions: " + c.minionCount;
        speedLabelBtn.displayString = "Extra Speed: +" + (int) c.speedBonusPercent + "%";
    }

    @Override
    protected void actionPerformed(GuiButton b) throws IOException {
        Config c = SkyProfit.config;
        switch (b.id) {
            case 0:
                SkyProfit.toggleMode();
                break;
            case 1:
                int sIdx = 0;
                for (int i = 0; i < SOURCES.length; i++) {
                    if (SOURCES[i].equalsIgnoreCase(c.dataSource)) { sIdx = i; break; }
                }
                c.dataSource = SOURCES[(sIdx + 1) % SOURCES.length];
                SkyProfit.bazaar.recompute();
                if (!c.dataSource.equals("fakepixel")) SkyProfit.bazaar.refreshNow();
                break;
            case 2:
                int idx = 0;
                for (int i = 0; i < SORTS.length; i++) {
                    if (SORTS[i].equalsIgnoreCase(c.sortBy)) { idx = i; break; }
                }
                c.sortBy = SORTS[(idx + 1) % SORTS.length];
                SkyProfit.bazaar.recompute();
                break;
            case 3:
                c.overlayEnabled = !c.overlayEnabled;
                break;
            case 4:
                c.autoTradeEnabled = !c.autoTradeEnabled;
                if (!c.autoTradeEnabled) {
                    c.autoLoopEnabled = false;
                    SkyProfit.trader.cancel();
                }
                break;
            case 5:
                c.autoLoopEnabled = !c.autoLoopEnabled;
                if (c.autoLoopEnabled) c.autoTradeEnabled = true;
                else SkyProfit.trader.cancel();
                break;
            case 6:
                c.ahSniperEnabled = !c.ahSniperEnabled;
                break;
            case 7:
                c.experimentSolverEnabled = !c.experimentSolverEnabled;
                break;
            case 8:
                c.orderWatcherEnabled = !c.orderWatcherEnabled;
                break;
            case 9:
                c.corruptSoil = !c.corruptSoil;
                break;
            case 10:
                int fIdx = 0;
                for (int i = 0; i < MinionCalc.FUEL_KEYS.length; i++) {
                    if (MinionCalc.FUEL_KEYS[i].equalsIgnoreCase(c.minionFuel)) { fIdx = i; break; }
                }
                c.minionFuel = MinionCalc.FUEL_KEYS[(fIdx + 1) % MinionCalc.FUEL_KEYS.length];
                break;
            case 11:
                c.antiAfkEnabled = !c.antiAfkEnabled;
                break;
            case 12:
                c.minionCount = Math.max(1, c.minionCount - 1);
                break;
            case 14:
                c.minionCount = Math.min(31, c.minionCount + 1);
                break;
            case 15:
                c.speedBonusPercent = Math.max(0, c.speedBonusPercent - 5);
                break;
            case 17:
                c.speedBonusPercent = Math.min(200, c.speedBonusPercent + 5);
                break;
            case 18:
                c.save();
                mc.displayGuiScreen(null);
                SkyProfit.fpScanner.startAutoScan();
                return;
            case 19:
                c.save();
                mc.displayGuiScreen(null);
                SkyProfit.ahScanner.startAutoScan(c.ahAutoScanPages);
                return;
            case 20:
                draggingHud = !draggingHud;
                activelyDragging = false;
                if (draggingHud && !c.overlayEnabled) c.overlayEnabled = true;
                break;
            case 21:
                c.reload();
                SkyProfit.minions.reload();
                SkyProfit.bazaar.rescheduleIfNeeded();
                SkyProfit.bazaar.recompute();
                break;
            case 23:
                c.purseFilterEnabled = !c.purseFilterEnabled;
                SkyProfit.bazaar.recompute();
                break;
            case 22:
                c.save();
                mc.displayGuiScreen(null);
                return;
        }
        c.save();
        updateLabels();
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        if (draggingHud && mouseButton == 0) {
            if (mouseX >= Overlay.lastX - 4 && mouseX <= Overlay.lastX + Overlay.lastBoxW + 4
                    && mouseY >= Overlay.lastY - 4 && mouseY <= Overlay.lastY + Overlay.lastBoxH + 4) {
                activelyDragging = true;
                dragOffsetX = mouseX - Overlay.lastX;
                dragOffsetY = mouseY - Overlay.lastY;
                return;
            }
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int clickedMouseButton, long timeSinceLastClick) {
        if (draggingHud && activelyDragging && clickedMouseButton == 0) {
            ScaledResolution sr = new ScaledResolution(mc);
            int maxX = Math.max(2, sr.getScaledWidth() - Overlay.lastBoxW - 4);
            int maxY = Math.max(2, sr.getScaledHeight() - Overlay.lastBoxH - 4);
            SkyProfit.config.overlayX = Math.max(2, Math.min(maxX, mouseX - dragOffsetX));
            SkyProfit.config.overlayY = Math.max(2, Math.min(maxY, mouseY - dragOffsetY));
        }
        super.mouseClickMove(mouseX, mouseY, clickedMouseButton, timeSinceLastClick);
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        if (activelyDragging) {
            activelyDragging = false;
            SkyProfit.config.save();
        }
        super.mouseReleased(mouseX, mouseY, state);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        drawCenteredString(fontRendererObj, "\u00a76SkyProfit v6.3 (Fakepixel Verified)", width / 2, titleY, 0xFFFFFF);
        if (SkyProfit.config.overlayEnabled) {
            Overlay.drawPanel(mc, SkyProfit.config, draggingHud);
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
