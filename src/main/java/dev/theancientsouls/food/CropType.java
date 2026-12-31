package dev.theancientsouls.food;

import dev.theancientsouls.trauma.FieldMedicine;
import dev.theancientsouls.food.harvest.HarvestTable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BeetrootBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CocoaBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.PitcherCropBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.TorchflowerCropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/** Only crops with known planting items, maturity stages and loot pools. */
enum CropType {
    WHEAT(CropBlock.AGE, Items.WHEAT, Items.WHEAT_SEEDS),
    BEET(BeetrootBlock.AGE, Items.BEETROOT, Items.BEETROOT_SEEDS),
    CARROT(CropBlock.AGE, Items.CARROT, Items.CARROT),
    POTATO(CropBlock.AGE, Items.POTATO, Items.POTATO),
    COCOA(CocoaBlock.AGE, Items.COCOA_BEANS, Items.COCOA_BEANS),
    WART(NetherWartBlock.AGE, Items.NETHER_WART, Items.NETHER_WART),
    BERRY(SweetBerryBushBlock.AGE, Items.SWEET_BERRIES, Items.SWEET_BERRIES),
    TORCHFLOWER(TorchflowerCropBlock.AGE, Items.TORCHFLOWER, Items.TORCHFLOWER_SEEDS, TorchflowerCropBlock.MAX_AGE),
    PITCHER(PitcherCropBlock.AGE, Items.PITCHER_PLANT, Items.PITCHER_POD),
    YARROW(CropBlock.AGE, FieldMedicine.YARROW.get(), FieldMedicine.SEEDS.get()),
    MELON(null, Items.MELON_SLICE, Items.MELON_SEEDS),
    PUMPKIN(null, Items.PUMPKIN, Items.PUMPKIN_SEEDS),
    RADISH(HarvestTable.Field.RADISH),
    PEA(HarvestTable.Field.PEA),
    TOMATO(HarvestTable.Field.TOMATO),
    MAIZE(HarvestTable.Field.MAIZE),
    ONION(HarvestTable.Field.ONION),
    OAT(HarvestTable.Field.OAT),
    CABBAGE(HarvestTable.Field.CABBAGE),
    LEEK(HarvestTable.Field.LEEK);

    final IntegerProperty age;
    final int max;
    final Item produce;
    final Item seed;

    CropType(HarvestTable.Field field) {
        this(CropBlock.AGE,field.produce.get(),field.seeds.get());
    }

    CropType(IntegerProperty age, Item produce, Item seed) {
        // Whole fruits appear ripe at a separate position from their stem.
        this(age, produce, seed, age == null ? 0 : age.getPossibleValues().size() - 1);
    }

    CropType(IntegerProperty age, Item produce, Item seed, int max) {
        this.age = age;
        this.max = max;
        this.produce = produce;
        this.seed = seed;
    }

    int stage(BlockState state) {
        // A flowering torchflower is a separate block with no age property.
        return age == null || state.is(Blocks.TORCHFLOWER) ? max : state.getValue(age);
    }

    BlockState advance(BlockState state) {
        int next = stage(state) + 1;
        return this == TORCHFLOWER ? ((CropBlock) Blocks.TORCHFLOWER_CROP).getStateForAge(next)
                : state.setValue(age, next);
    }

    boolean ripe(BlockState state) {
        return stage(state) == max;
    }

    static boolean pitcherTop(BlockState state) {
        return state.is(Blocks.PITCHER_CROP) && state.getValue(PitcherCropBlock.HALF) == DoubleBlockHalf.UPPER;
    }

    static CropType of(BlockState state) {
        if (state.is(Blocks.WHEAT)) return WHEAT;
        if (state.is(Blocks.BEETROOTS)) return BEET;
        if (state.is(Blocks.CARROTS)) return CARROT;
        if (state.is(Blocks.POTATOES)) return POTATO;
        if (state.is(Blocks.COCOA)) return COCOA;
        if (state.is(Blocks.NETHER_WART)) return WART;
        if (state.is(Blocks.SWEET_BERRY_BUSH)) return BERRY;
        if (state.is(Blocks.TORCHFLOWER_CROP) || state.is(Blocks.TORCHFLOWER)) return TORCHFLOWER;
        if (state.is(Blocks.PITCHER_CROP) && !pitcherTop(state)) return PITCHER;
        if (state.is(Blocks.MELON)) return MELON;
        if (state.is(Blocks.PUMPKIN)) return PUMPKIN;
        if (state.is(FieldMedicine.CROP.get())) return YARROW;
        if (state.getBlock() instanceof HarvestTable.FieldCrop planted) return switch(planted.field) {
            case RADISH -> RADISH;
            case PEA -> PEA;
            case TOMATO -> TOMATO;
            case MAIZE -> MAIZE;
            case ONION -> ONION;
            case OAT -> OAT;
            case CABBAGE -> CABBAGE;
            case LEEK -> LEEK;
        };
        return null;
    }
}
