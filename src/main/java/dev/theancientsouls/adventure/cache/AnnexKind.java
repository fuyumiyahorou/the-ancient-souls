package dev.theancientsouls.adventure.cache;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import static net.minecraft.world.level.block.Blocks.*;

enum AnnexKind {
    GUILD(STONE_BRICKS,OAK_LOG,SMITHING_TABLE,Items.EMERALD,EntityType.IRON_GOLEM),
    QUAY(SPRUCE_PLANKS,STRIPPED_OAK_LOG,CARTOGRAPHY_TABLE,Items.GOLD_NUGGET,EntityType.SPIDER),
    HULK(DARK_OAK_PLANKS,STRIPPED_SPRUCE_LOG,PRISMARINE,Items.PRISMARINE_CRYSTALS,EntityType.DROWNED),
    DIVE(PRISMARINE,CUT_SANDSTONE,SEA_LANTERN,Items.PRISMARINE_SHARD,EntityType.DROWNED),
    TIDE(PRISMARINE_BRICKS,DARK_PRISMARINE,SEA_LANTERN,Items.WET_SPONGE,EntityType.GUARDIAN),
    ICE(SNOW_BLOCK,PACKED_ICE,BLUE_ICE,Items.GOLDEN_APPLE,EntityType.POLAR_BEAR),
    COVEN(SPRUCE_PLANKS,MANGROVE_LOG,CAULDRON,Items.FERMENTED_SPIDER_EYE,EntityType.WITCH),
    SUN(CUT_SANDSTONE,CHISELED_SANDSTONE,ORANGE_TERRACOTTA,Items.GOLD_INGOT,EntityType.HUSK),
    VINE(MOSSY_STONE_BRICKS,CHISELED_STONE_BRICKS,MOSS_BLOCK,Items.COCOA_BEANS,EntityType.SPIDER),
    DIG(MUD_BRICKS,PACKED_MUD,CYAN_GLAZED_TERRACOTTA,Items.BRICK,EntityType.SPIDER),
    DRILL(TUFF_BRICKS,CHISELED_TUFF_BRICKS,COPPER_BULB,Items.WIND_CHARGE,EntityType.BREEZE),
    MINE(COBBLESTONE,OAK_LOG,BLAST_FURNACE,Items.RAW_IRON,EntityType.CAVE_SPIDER),
    YARD(COBBLESTONE,DARK_OAK_LOG,TARGET,Items.ARROW,EntityType.PILLAGER),
    LODGE(DARK_OAK_PLANKS,STRIPPED_DARK_OAK_LOG,BOOKSHELF,Items.LAPIS_LAZULI,EntityType.VINDICATOR),
    RIFT(STONE_BRICKS,BLACKSTONE,CRYING_OBSIDIAN,Items.OBSIDIAN,EntityType.ZOMBIFIED_PIGLIN),
    DROWNED_RIFT(PRISMARINE,BLACKSTONE,CRYING_OBSIDIAN,Items.OBSIDIAN,EntityType.DROWNED),
    ASH(BLACKSTONE,POLISHED_BLACKSTONE_BRICKS,MAGMA_BLOCK,Items.OBSIDIAN,EntityType.MAGMA_CUBE),
    MINT(POLISHED_BLACKSTONE_BRICKS,POLISHED_BLACKSTONE, GILDED_BLACKSTONE,Items.GOLD_INGOT,EntityType.PIGLIN),
    BONES(SOUL_SOIL,BONE_BLOCK,CHISELED_NETHER_BRICKS,Items.BONE,EntityType.MAGMA_CUBE);

    final Block floor, post, prop;
    final Item prize;
    final EntityType<? extends Mob> resident;

    AnnexKind(Block floor, Block post, Block prop, Item prize, EntityType<? extends Mob> resident) {
        this.floor=floor;
        this.post=post;
        this.prop=prop;
        this.prize=prize;
        this.resident=resident;
    }

    boolean wet() { return this==HULK || this==DIVE || this==TIDE || this==DROWNED_RIFT; }
    boolean nether() { return this==ASH || this==MINT || this==BONES; }
    boolean dig() { return this==DIG || this==MINE || this==DRILL; }
    boolean wreck() { return this==HULK || this==QUAY; }
}
