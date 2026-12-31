package dev.theancientsouls.survival;

import java.util.Locale;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Environmental injury goes through vanilla damage, the six body parts and the normal death path. */
enum Hazard {
    PARASITES, HYPOTHERMIA, HEATSTROKE, DEHYDRATION;

    final ResourceKey<DamageType> type = ResourceKey.create(Registries.DAMAGE_TYPE,
            ResourceLocation.fromNamespaceAndPath(MOD_ID, name().toLowerCase(Locale.ROOT)));

    DamageSource source(ServerPlayer player) {
        return new DamageSource(player.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(type));
    }

    void hurt(ServerPlayer player) {
        if (player.isAlive()) player.hurt(source(player), 1);
    }

    void alert(ServerPlayer player) {
        player.displayClientMessage(Component.translatable("survival." + MOD_ID + "." + type.location().getPath()), true);
    }
}
