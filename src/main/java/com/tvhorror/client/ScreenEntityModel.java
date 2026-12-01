package com.tvhorror.client;

import com.tvhorror.TvHorror;
import com.tvhorror.entity.ScreenEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;

/** Loads geo/entity/screen_entity.geo.json, animations/entity/screen_entity.animation.json, textures/entity/screen_entity.png. */
public class ScreenEntityModel extends DefaultedEntityGeoModel<ScreenEntity> {
    public ScreenEntityModel() {
        super(new ResourceLocation(TvHorror.MODID, "screen_entity"), true);
    }
}
