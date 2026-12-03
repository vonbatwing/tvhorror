package com.tvhorror;

import com.tvhorror.block.MirrorBlock;
import com.tvhorror.block.MirrorBlockEntity;
import com.tvhorror.block.TvBlock;
import com.tvhorror.block.TvBlockEntity;
import com.tvhorror.entity.ScreenEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraftforge.common.ForgeSpawnEggItem;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModRegistry {
    private ModRegistry() {}

    public static final DeferredRegister<Block> BLOCKS =
            DeferredRegister.create(ForgeRegistries.BLOCKS, TvHorror.MODID);
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, TvHorror.MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, TvHorror.MODID);
    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, TvHorror.MODID);
    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, TvHorror.MODID);

    // ------------------------------------------------------------------ TV
    public static final RegistryObject<Block> TV = BLOCKS.register("tv", () -> new TvBlock(
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(1.5f)
                    .sound(SoundType.WOOD)
                    .noOcclusion()
                    .pushReaction(PushReaction.BLOCK)
                    .lightLevel(state -> state.getValue(TvBlock.LIT) ? 7 : 0)));

    public static final RegistryObject<Item> TV_ITEM =
            ITEMS.register("tv", () -> new BlockItem(TV.get(), new Item.Properties()));

    public static final RegistryObject<BlockEntityType<TvBlockEntity>> TV_BLOCK_ENTITY =
            BLOCK_ENTITIES.register("tv", () -> BlockEntityType.Builder.of(TvBlockEntity::new, TV.get()).build(null));

    // ------------------------------------------------------------------ mirror
    public static final RegistryObject<Block> MIRROR = BLOCKS.register("mirror", () -> new MirrorBlock(
            BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD)
                    .strength(1.0f)
                    .sound(SoundType.GLASS)
                    .noOcclusion()));

    public static final RegistryObject<Item> MIRROR_ITEM =
            ITEMS.register("mirror", () -> new BlockItem(MIRROR.get(), new Item.Properties()));

    public static final RegistryObject<BlockEntityType<MirrorBlockEntity>> MIRROR_BLOCK_ENTITY =
            BLOCK_ENTITIES.register("mirror", () -> BlockEntityType.Builder.of(MirrorBlockEntity::new, MIRROR.get()).build(null));

    // ------------------------------------------------------------------ the creature
    // The model is ~3.9 blocks tall; the hitbox is kept under 3 blocks so it fits through normal rooms.
    public static final RegistryObject<EntityType<ScreenEntity>> SCREEN_ENTITY = ENTITIES.register("screen_entity",
            () -> EntityType.Builder.of(ScreenEntity::new, MobCategory.MONSTER)
                    .sized(0.8f, 2.9f)
                    .fireImmune()
                    .clientTrackingRange(10)
                    .build("screen_entity"));

    public static final RegistryObject<Item> SCREEN_ENTITY_SPAWN_EGG = ITEMS.register("screen_entity_spawn_egg",
            () -> new ForgeSpawnEggItem(SCREEN_ENTITY, 0x121214, 0x8f6470, new Item.Properties()));

    // ------------------------------------------------------------------ creative tab "TV Horror"
    public static final RegistryObject<CreativeModeTab> TAB = TABS.register("main", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.tvhorror"))
            .icon(() -> new ItemStack(TV_ITEM.get()))
            .displayItems((params, output) -> {
                output.accept(TV_ITEM.get());
                output.accept(MIRROR_ITEM.get());
                output.accept(SCREEN_ENTITY_SPAWN_EGG.get());
            })
            .build());

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        ENTITIES.register(modBus);
        TABS.register(modBus);
    }
}
