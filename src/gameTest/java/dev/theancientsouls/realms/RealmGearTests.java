package dev.theancientsouls.realms;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.accessories.Accessories;
import dev.theancientsouls.combat.Combat;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.equipment.AnvilRepairs;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.EquipmentTemplate;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.equipment.PartGrades;
import dev.theancientsouls.materials.Materials;
import dev.theancientsouls.traits.Linings;
import dev.theancientsouls.travel.Travel;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RealmGearTests {
    private static ItemStack craft(GameTestHelper t, int kind) {
        var level = t.getLevel();
        var reward = RealmGear.material(kind, 2);
        var gap = ItemStack.EMPTY;
        var leather = new ItemStack(Items.LEATHER);
        var thread = new ItemStack(Items.STRING);
        var ingot = Materials.EMBER_STEEL_INGOT.toStack();
        var gem = Materials.AETHER_CRYSTAL.toStack();
        var grid = switch (kind) {
            case 1 -> CraftingInput.of(3,2,List.of(leather, new ItemStack(Items.PRISMARINE_SHARD), leather, gap, reward, gap));
            case 2 -> CraftingInput.of(3,3,List.of(gap, gap, reward, gap, ingot, gap, ingot, gap, gap));
            default -> CraftingInput.of(3,3,List.of(thread, gap, thread, gem, reward, gem, gap, new ItemStack(Items.ENDER_PEARL), gap));
        };
        var holder = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, grid, level).orElseThrow();
        var item = holder.value().assemble(grid, level.registryAccess());
        var id = BuiltInRegistries.ITEM.getKey(item.getItem());
        t.assertTrue(reward.getCount() == 2 && item.getCount() == 1
                && holder.id().equals(id.withPrefix(kind == 3 ? "accessories/" : "equipment/")), "incorrect recipe " + kind);
        reward.set(DataComponents.CUSTOM_NAME, Component.literal("kept"));
        t.assertTrue(!holder.value().matches(grid, level), "spent named relic");
        return item;
    }

    @GameTest(template = "empty", batch = "realm_gear")
    public static void currentLining(GameTestHelper t) {
        var p = new FakePlayer(t.getLevel(), new GameProfile(UUID.randomUUID(), "swimmer"));
        p.setGameMode(GameType.SURVIVAL);
        var feet = new BlockPos(1,1,1);
        t.setBlock(feet, Blocks.WATER);
        t.setBlock(feet.above(), Blocks.WATER);
        p.setPos(t.absolutePos(feet).getBottomCenter());
        for (int i = 0; i < 3; i++) p.baseTick();
        p.setSwimming(true);
        p.setAirSupply(100);
        p.tickCount = 10;
        var tick = new PlayerTickEvent.Post(p);
        var lining = craft(t, 1);
        t.assertTrue(lining.is(Linings.CURRENT.get()) && p.isUnderWater() && p.isSwimming(), "invalid swimming setup");
        lining.setDamageValue(lining.getMaxDamage());
        var chest = Equipment.assemble(Fittings.core("iron_chestplate"), new ItemStack(Items.STICK), lining);
        p.setItemSlot(EquipmentSlot.CHEST, chest);
        RealmGear.tick(tick);
        t.assertTrue(p.getAirSupply() == 100 && Combat.stamina(p) == 100, "broken lining triggered");
        var restored = AnvilRepairs.options(chest, new ItemStack(Items.LEATHER, 2)).getFirst().result();
        p.setItemSlot(EquipmentSlot.CHEST, restored);
        p.setItemSlot(EquipmentSlot.FEET, Equipment.assemble(Fittings.core("iron_boots"),
                new ItemStack(Items.STICK), Linings.CURRENT.toStack()));
        RealmGear.tick(tick);
        t.assertTrue(p.hasEffect(MobEffects.DOLPHINS_GRACE) && p.getAirSupply() == 150
                && Combat.stamina(p) == 88, "swim boost or stacking");
        p.removeEffect(MobEffects.DOLPHINS_GRACE);
        RealmGear.tick(tick);
        t.assertTrue(p.getAirSupply() == 150 && Combat.stamina(p) == 88, "current cooldown");
        t.succeed();
    }

    @GameTest(template = "empty", batch = "realm_gear")
    public static void brandSpear(GameTestHelper t) {
        var p = new FakePlayer(t.getLevel(), new GameProfile(UUID.randomUUID(), "brand"));
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(t.absolutePos(new BlockPos(1,1,1)).getBottomCenter());
        var grip = craft(t, 2);
        var spear = Equipment.create("spear", "iron");
        var parts = Equipment.parts(spear);
        parts.set(1, grip);
        spear = Equipment.withParts(spear, parts);
        t.assertTrue(PartGrades.key(grip).equals("ember_steel") && Equipment.gripWeight(spear) == 3
                && !EquipmentTemplate.DAGGER.accepts(1, grip), "invalid grip or material");
        p.setItemSlot(EquipmentSlot.MAINHAND, spear);
        p.igniteForTicks(80);
        var enemy = EntityType.BLAZE.create(t.getLevel());
        enemy.setPos(p.position().add(0, 0, 1));
        enemy.hurt(p.damageSources().playerAttack(p), 1);
        t.assertTrue(p.isOnFire() && Combat.stamina(p) == 100, "failed crouch condition");
        p.setShiftKeyDown(true);
        enemy.invulnerableTime = 0;
        enemy.hurt(p.damageSources().playerAttack(p), 1);
        t.assertTrue(p.isOnFire() && Combat.stamina(p) == 100, "untrained quench");
        PlayerState.setSkill(p, "attack", Equipment.level(spear));
        enemy.invulnerableTime = 0;
        enemy.hurt(p.damageSources().playerAttack(p), 1);
        t.assertTrue(!p.isOnFire() && p.hasEffect(MobEffects.FIRE_RESISTANCE)
                && Combat.stamina(p) == 86, "failed quench");
        p.removeEffect(MobEffects.FIRE_RESISTANCE);
        enemy.invulnerableTime = 0;
        enemy.hurt(p.damageSources().playerAttack(p), 1);
        t.assertTrue(!p.hasEffect(MobEffects.FIRE_RESISTANCE) && Combat.stamina(p) == 86, "quench cooldown");
        grip.setDamageValue(grip.getMaxDamage());
        var broken = Equipment.withParts(spear, parts);
        var fixed = AnvilRepairs.options(broken, Materials.EMBER_STEEL_INGOT.toStack(2)).getFirst();
        t.assertTrue(Equipment.broken(broken) && !Equipment.broken(fixed.result()), "grip break or repair");
        t.succeed();
    }

    private static void mark(ServerPlayer p, BlockPos feet) {
        p.setPos(feet.getBottomCenter());
        p.setOnGround(true);
        p.tickCount = 100;
        RealmGearAnchor.tick(p);
        p.setOnGround(false);
        p.setPos(8.5, p.level().getMinBuildHeight() - 16, 8.5);
        p.fallDistance = 60;
    }

    @GameTest(template = "empty", batch = "realm_gear")
    public static void veilAnchor(GameTestHelper t) {
        var level = t.getLevel().getServer().getLevel(Level.END);
        var floor = new BlockPos(8,205,8);
        var old = level.getBlockState(floor);
        t.assertTrue(old.isAir() && RealmGear.material(4,1).isEmpty() && RealmGear.material(1,0).isEmpty()
                && RealmGear.material(2,65).isEmpty(), "invalid material or occupied test site");
        var profile = new GameProfile(UUID.randomUUID(), "anchor");
        var info = ClientInformation.createDefault();
        var p = new ServerPlayer(level.getServer(), level, profile, info);
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(connection);
        try {
            NetworkRegistry.configureMockConnection(connection);
            new ServerGamePacketListenerImpl(level.getServer(), connection, p,
                    new CommonListenerCookie(profile, 0, info, false, ConnectionType.NEOFORGE));
            p.setGameMode(GameType.SURVIVAL);
            var rack = NonNullList.withSize(Accessories.SIZE, ItemStack.EMPTY);
            rack.set(2, craft(t, 3));
            Accessories.replace(p, Accessories.encode(p, rack));
            level.setBlock(floor, Blocks.END_STONE.defaultBlockState(), 2);
            mark(p, floor.above());
            RealmGearAnchor.leave(new PlayerEvent.PlayerChangedDimensionEvent(p, Level.END, Level.OVERWORLD));
            RealmGearAnchor.tick(p);
            t.assertTrue(p.getY() < 0, "anchor leaked across dimension visits");
            mark(p, floor.above());
            var empty = NonNullList.withSize(Accessories.SIZE, ItemStack.EMPTY);
            Accessories.replace(p, Accessories.encode(p, empty));
            RealmGearAnchor.tick(p);
            Accessories.replace(p, Accessories.encode(p, rack));
            RealmGearAnchor.tick(p);
            t.assertTrue(p.getY() < 0, "removed anchor still rescued player");
            mark(p, floor.above());
            p.setPos(p.position().add(65, 0, 0));
            RealmGearAnchor.tick(p);
            t.assertTrue(p.getY() < 0, "out of range rescue");
            mark(p, floor.above());
            level.setBlock(floor, old, 2);
            RealmGearAnchor.tick(p);
            level.setBlock(floor, Blocks.END_STONE.defaultBlockState(), 2);
            RealmGearAnchor.tick(p);
            t.assertTrue(p.getY() < 0 && Combat.stamina(p) == 100, "unsafe rescue or stale anchor reused");
            mark(p, floor.above());
            PlayerState.vitals(p).putFloat("stamina", 0);
            PlayerState.permanent(p).putLong("delve_vault", level.getGameTime()+400);
            RealmGearAnchor.tick(p);
            t.assertTrue(p.blockPosition().equals(floor.above()) && p.fallDistance == 0 && Combat.stamina(p) == 0
                    && PlayerState.permanent(p).getLong("realm_anchor") == level.getGameTime()+2400,
                    "rescue failed while exhausted or shared a cooldown");
            PlayerState.vitals(p).putFloat("stamina", 100);
            mark(p, floor.above());
            RealmGearAnchor.tick(p);
            t.assertTrue(p.getY() < 0 && Combat.stamina(p) == 100, "anchor cooldown bypass");
            var far = new BlockPos(1254444,180,1255555);
            t.assertTrue(!Travel.clear(level, far) && level.getChunkSource().getChunkNow(far.getX() >> 4, far.getZ() >> 4) == null,
                    "anchor safety check forced a chunk");
        } finally {
            level.setBlock(floor, old, 2);
            channel.finishAndReleaseAll();
        }
        t.succeed();
    }
}
