package com.tvhorror.client;

import com.tvhorror.network.TvNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

/** The struggle: mash SPACE before it drags you through the glass. */
public class QteScreen extends Screen {
    private final int totalTicks;
    private final int needed;
    private int ticksLeft;
    private int presses;
    private boolean done;
    private float shake;
    /** Holding SPACE down doesn't count: each press has to be a fresh one. */
    private boolean armed = true;

    public QteScreen(int ticks, int presses) {
        super(Component.literal("Struggle"));
        this.totalTicks = ticks;
        this.ticksLeft = ticks;
        this.needed = presses;
    }

    @Override
    public void tick() {
        if (done) return;
        if (--ticksLeft <= 0) finish(false);
        shake *= 0.7f;
    }

    private void press() {
        if (done) return;
        presses++;
        shake = 6f;
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.PLAYER_ATTACK_WEAK, 0.7f + presses * 0.03f, 0.6f));
        if (presses >= needed) finish(true);
    }

    private void finish(boolean success) {
        if (done) return;
        done = true;
        TvNetwork.CHANNEL.sendToServer(new TvNetwork.QteResult(success));
        HorrorEffects.endGrabLook();
        onClose();
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_SPACE) {
            if (armed) {
                armed = false;
                press();
            }
            return true;
        }
        return true; // swallow everything else (including Escape)
    }

    @Override
    public boolean keyReleased(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_SPACE) armed = true;
        return true;
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        return true;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int w = width, h = height;
        float t = (System.currentTimeMillis() % 100000) / 1000f;
        int sx = (int) (Mth.sin(t * 40f) * shake), sy = (int) (Mth.cos(t * 37f) * shake);
        g.fill(0, 0, w, h, 0x55200000);

        String title = "STRUGGLE!";
        g.pose().pushPose();
        g.pose().translate(w / 2f + sx, h / 2f - 50 + sy, 0);
        g.pose().scale(3f, 3f, 1f);
        g.drawCenteredString(font, title, 0, 0, 0xFFFF3030);
        g.pose().popPose();

        boolean blink = (System.currentTimeMillis() / 200) % 2 == 0;
        g.drawCenteredString(font, "MASH  [ SPACE ]", w / 2 + sx, h / 2 - 8 + sy, blink ? 0xFFFFFFFF : 0xFFFFC0C0);

        // how close you are to breaking free
        int bw = 220, bx = w / 2 - bw / 2, by = h / 2 + 14;
        g.fill(bx - 2, by - 2, bx + bw + 2, by + 12, 0xFF000000);
        int fill = (int) (bw * Math.min(1f, presses / (float) needed));
        g.fill(bx, by, bx + fill, by + 10, 0xFFE0E0E0);
        // how long until it pulls you in
        int tw = (int) (bw * Math.max(0f, (ticksLeft - partialTick) / totalTicks));
        g.fill(bx, by + 16, bx + tw, by + 19, 0xFFB01010);
        super.render(g, mouseX, mouseY, partialTick);
    }
}
