package dev.theancientsouls.golden.tribe;

import java.util.Locale;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import java.util.List;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Stable indices shared with PiglinTrade. An outpost keeps its expedition's origin, not the local biome. */
enum Tribe {
    REDGOLD(Biomes.NETHER_WASTES,Blocks.CUT_COPPER,Blocks.RED_TERRACOTTA,"axe","golden","pickaxe","steel",3),
    BLOODFANG(Biomes.CRIMSON_FOREST,Blocks.CRIMSON_STEM,Blocks.CRIMSON_PLANKS,"dagger","leather","dagger","ember_steel",3),
    ASH(Biomes.WARPED_FOREST,Blocks.WARPED_STEM,Blocks.WARPED_PLANKS,"crossbow","chainmail","spear","violet_steel",3),
    BLACKROCK(Biomes.SOUL_SAND_VALLEY,Blocks.BONE_BLOCK,Blocks.CHISELED_POLISHED_BLACKSTONE,"spear","iron","sword","dark_steel",4),
    FURNACE(Biomes.BASALT_DELTAS,Blocks.POLISHED_BASALT,Blocks.RED_NETHER_BRICKS,"sword","bronze","axe","ember_steel",4);

    static final Tribe[] ALL=values();
    final String id=name().toLowerCase(Locale.ROOT);
    final ResourceKey<Biome> biome;
    final Block post,roof;
    final String weapon,armor;
    final String tool,metal;
    final int grade;

    Tribe(ResourceKey<Biome> biome,Block post,Block roof,String weapon,String armor,String tool,String metal,int grade) {
        this.biome=biome;
        this.post=post;
        this.roof=roof;
        this.weapon=weapon;
        this.armor=armor;
        this.tool=tool;
        this.metal=metal;
        this.grade=grade;
    }

    static ItemStack kit(String id) {
        return Equipment.assemble(Fittings.core(id),new ItemStack(Items.STICK),new ItemStack(Items.STRING));
    }

    ItemStack weapon(boolean chief) {
        String shape=chief ? tool : weapon;
        if (shape.equals("crossbow")) return kit("crossbow");
        String alloy=chief ? metal : this==REDGOLD ? "gold" : "iron";
        var result=Equipment.create(shape,alloy);
        if (!shape.equals("sword")) return result;
        var parts=Equipment.parts(result);
        return EquipmentTemplate.SWORD.assemble(List.of(parts.getFirst(),parts.get(1),Equipment.guard(alloy),parts.get(2)));
    }

    static Tribe local(Holder<Biome> biome) {
        for (var tribe:ALL) if (biome.is(tribe.biome)) return tribe;
        return null;
    }

    Tribe foreign(long hash) {
        return ALL[(ordinal()+1+Math.floorMod(hash,ALL.length-1))%ALL.length];
    }
}
