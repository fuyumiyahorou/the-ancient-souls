package dev.theancientsouls.end.islands;

import java.util.List;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.RandomSupport;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** A biome palette belongs to one decoded source. No static holders survive a world change. */
public final class IslandBands {
    public static final ResourceKey<Biome> FOREST=key("chorus_forest");
    public static final ResourceKey<Biome> CLIFFS=key("dragon_scarps");
    public static final ResourceKey<Biome> PLATEAU=key("end_plateau");
    public static final ResourceKey<Biome> RIFT=key("void_rift");
    public static final ResourceKey<Biome> STEPPE=key("starlit_wastes");
    public static final ResourceKey<Biome> SILENT=key("silent_isles");
    public static final ResourceKey<Biome> SEA=key("star_sea");
    public static final TagKey<Biome> MID=tag("island_mid");
    public static final TagKey<Biome> EDGE=tag("island_edge");
    public static final TagKey<Biome> ALL=tag("island_all");
    public static final List<ResourceKey<Biome>> BIOMES=List.of(FOREST,CLIFFS,PLATEAU,RIFT,STEPPE,SILENT,SEA);
    private final List<Holder<Biome>> palette;

    private static ResourceKey<Biome> key(String id) {
        return ResourceKey.create(Registries.BIOME,ResourceLocation.fromNamespaceAndPath(MOD_ID,id));
    }

    private static TagKey<Biome> tag(String id) {
        return TagKey.create(Registries.BIOME,ResourceLocation.fromNamespaceAndPath(MOD_ID,id));
    }

    public IslandBands(Holder<Biome> original) {
        var registry=original instanceof Holder.Reference<Biome> ref ? ref.unwrapLookup() : null;
        if (registry==null || BIOMES.stream().anyMatch(k->registry.get(k).isEmpty())) palette=List.of();
        else palette=BIOMES.stream().<Holder<Biome>>map(registry::getOrThrow).toList();
    }

    public Stream<Holder<Biome>> possible(Stream<Holder<Biome>> original) {
        return Stream.concat(original,palette.stream());
    }

    /** One irregular patch per 128-block cell, clipped to vanilla's seeded land class.
     * No Y dependency, new density sampling, chunk loads, caches or distance bands. */
    public Holder<Biome> select(Holder<Biome> original,int quartX,int quartZ) {
        if (palette.isEmpty() || original.is(Biomes.THE_END)) return original;
        int x=quartX>>2,z=quartZ>>2;
        if ((long)x*x+(long)z*z<=4096) return original;
        long hash=RandomSupport.mixStafford13(ChunkPos.asLong(x>>3,z>>3)^0xa24baed4963ee407L);
        int dx=(x&7)-2-(int)(hash&3),dz=(z&7)-2-(int)((hash>>>2)&3);
        int reach=5+(int)((hash>>>4)&3);
        if (dx*dx+dz*dz>reach) return original;
        if (original.is(Biomes.END_HIGHLANDS)) return palette.get((int)((hash>>>8)%3));
        if (original.is(Biomes.END_MIDLANDS)) return palette.get(3+(int)((hash>>>10)&1));
        if (original.is(Biomes.END_BARRENS)) return palette.get(5);
        return original.is(Biomes.SMALL_END_ISLANDS) ? palette.get(6) : original;
    }
}
