package dev.theancientsouls.affinity;

import com.mojang.logging.LogUtils;
import dev.theancientsouls.bosses.GuardianIdentity;
import dev.theancientsouls.expedition.BossIdentities;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.IntStream;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Vex;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.TagsUpdatedEvent;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Target affiliations, never inferred from a display name, equipment, biome or current dimension. */
@EventBusSubscriber(modid = MOD_ID)
public enum Affinity {
    ILLAGER, CURSE, MYTH, NATURE, ENDER, GOLD, AQUATIC;

    private static final Affinity[] ALL=values();
    private static final List<Set<Affinity>> SETS=IntStream.range(0,1 << ALL.length)
            .mapToObj(Affinity::members).toList();
    static final TagKey<EntityType<?>> BEASTS=tag("faction_beasts");
    private final TagKey<EntityType<?>> types=tag(name().toLowerCase(Locale.ROOT));
    private final int bit=1 << ordinal();

    private static TagKey<EntityType<?>> tag(String path) {
        return TagKey.create(Registries.ENTITY_TYPE,ResourceLocation.fromNamespaceAndPath(MOD_ID,"affinity/"+path));
    }

    private static Set<Affinity> members(int mask) {
        var result=EnumSet.noneOf(Affinity.class);
        for (var affinity:ALL) if ((mask & affinity.bit)!=0) result.add(affinity);
        return Collections.unmodifiableSet(result);
    }

    static int base(EntityType<?> type) {
        int mask=0;
        for (var affinity:ALL) if (type.is(affinity.types)) mask|=affinity.bit;
        return mask;
    }

    // Use current bound tags directly. A reload never leaves a stale copy in an entity or a saved game.
    private static int resolve(LivingEntity target) {
        var type=target.getType();
        int mask=base(type);
        if (Integer.bitCount(mask)>2) return 0;
        if (target instanceof Vex vex) {
            // A data pack putting all vexes in raiders must not turn a player's summon into an illager.
            mask &= ~ILLAGER.bit;
            if (FactionOrigin.illagerSummon(vex)) mask|=ILLAGER.bit;
        } else if (type==EntityType.WITHER && BossIdentities.isVoidWither(target)
                || type==EntityType.PHANTOM && GuardianIdentity.isGuardian(target)) {
            mask|=ENDER.bit;
        } else if (target instanceof Mob mob && type.is(BEASTS)) {
            var side=FactionOrigin.side(mob);
            if (side!=null) mask=(mask & ~NATURE.bit) | side.bit;
        }
        return mask;
    }

    public boolean matches(LivingEntity target) { return of(target).contains(this); }

    /** Immutable, in enum order. A malformed triple is rejected as a whole, not silently truncated. */
    public static Set<Affinity> of(LivingEntity target) { return checked(resolve(target)); }

    static Set<Affinity> checked(int mask) {
        return Integer.bitCount(mask)<=2 ? SETS.get(mask) : Set.of();
    }

    /** Mark a trained beast at creation. Repeating the same affiliation is safe. */
    public static boolean markFaction(Mob mob,Affinity side) {
        return FactionOrigin.mark(mob,side);
    }

    @SubscribeEvent
    public static void validate(TagsUpdatedEvent event) {
        if (!event.shouldUpdateStaticData()) return;
        var registry=event.getRegistryAccess().registryOrThrow(Registries.ENTITY_TYPE);
        for (var type:registry) {
            int mask=base(type);
            check(registry.getKey(type),"base",mask);
            if (type==EntityType.WITHER || type==EntityType.PHANTOM)
                check(registry.getKey(type),"End variant",mask | ENDER.bit);
            if (type==EntityType.VEX)
                check(registry.getKey(type),"illager summon",mask | ILLAGER.bit);
            if (type.is(BEASTS)) for (var side:ALL)
                if (FactionOrigin.allowed(side))
                    check(registry.getKey(type),side.name(),(mask & ~NATURE.bit) | side.bit);
        }
    }

    private static void check(ResourceLocation id,String variant,int mask) {
        if (Integer.bitCount(mask)>2)
            LogUtils.getLogger().error("Invalid affinities for {} ({}): {}. Limit is two; disabling this combination.",
                    id,variant,SETS.get(mask));
    }
}
