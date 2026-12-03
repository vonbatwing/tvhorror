package com.tvhorror.client;

import com.tvhorror.network.TvNetwork;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** Crouch + right-click a TV with an empty hand: paste any video link. */
public class TvUrlScreen extends Screen {
    private final BlockPos pos;
    private final String initial;
    private EditBox box;

    public TvUrlScreen(BlockPos pos, String initial) {
        super(Component.literal("Old Television"));
        this.pos = pos;
        this.initial = initial == null ? "" : initial;
    }

    @Override
    protected void init() {
        int cx = width / 2, cy = height / 2;
        box = new EditBox(font, cx - 160, cy - 10, 320, 20, Component.literal("Video link"));
        box.setMaxLength(TvNetwork.SetUrl.MAX_LENGTH);
        box.setValue(initial);
        box.setHint(Component.literal("https://www.youtube.com/watch?v=...  or a .mp4 link / file path"));
        addRenderableWidget(box);
        setInitialFocus(box);
        addRenderableWidget(Button.builder(Component.literal("Play"), b -> submit())
                .bounds(cx - 160, cy + 18, 156, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose())
                .bounds(cx + 4, cy + 18, 156, 20).build());
    }

    private void submit() {
        String url = box.getValue().trim();
        if (!url.isEmpty()) TvNetwork.CHANNEL.sendToServer(new TvNetwork.SetUrl(pos, url));
        onClose();
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            submit();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        g.drawCenteredString(font, title, width / 2, height / 2 - 44, 0xFFFFFF);
        g.drawCenteredString(font, Component.literal("Paste a video link and press Play."), width / 2, height / 2 - 28, 0xA0A0A0);
        super.render(g, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
