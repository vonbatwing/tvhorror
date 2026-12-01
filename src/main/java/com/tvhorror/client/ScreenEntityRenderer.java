package com.tvhorror.client;

import com.tvhorror.entity.ScreenEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public class ScreenEntityRenderer extends GeoEntityRenderer<ScreenEntity> {
    public ScreenEntityRenderer(EntityRendererProvider.Context context) {
        super(context, new ScreenEntityModel());
        this.shadowRadius = 0.45f;
        // Draws textures/entity/screen_entity_glowmask.png fullbright: the eyes glow in the dark.
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
    }
}
