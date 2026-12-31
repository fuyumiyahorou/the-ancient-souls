package dev.theancientsouls.trauma;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static net.minecraft.world.InteractionHand.MAIN_HAND;
import static net.minecraft.world.InteractionHand.OFF_HAND;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.materials.Materials;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class FieldMedicineTests {
    private static ItemStack craft(ServerLevel level, ItemLike... ingredients) {
        var stacks = java.util.Arrays.stream(ingredients).map(ItemStack::new).toList();
        var input = CraftingInput.of(2, 2, stacks);
        return level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level).orElseThrow()
                .value().assemble(input, level.registryAccess());
    }

    @GameTest(template = "site", batch = "yarrow_year")
    public static void growAndHarvestAcrossYear(GameTestHelper test) {
        var world = test.getLevel();
        var pos = test.absolutePos(new BlockPos(8, 3, 8));
        var old = world.getBiome(pos).unwrapKey().orElseThrow();
        long previous = world.getDayTime();
        try {
            test.setBiome(Biomes.PLAINS);
            world.setDayTime(111L * 24000 + 6000);
            var crop = FieldMedicine.CROP.get();
            var seeds = craft(world, Items.WHEAT_SEEDS, Items.OXEYE_DAISY, Items.AIR, Items.AIR);
            test.assertTrue(seeds.is(FieldMedicine.SEEDS.get()) && seeds.getCount() == 2
                    && FieldMedicine.SEEDS.get().getBlock() == crop, "unreachable planting item");
            world.setBlock(pos.below(), Blocks.FARMLAND.defaultBlockState(), Block.UPDATE_CLIENTS);
            world.setBlock(pos, crop.getStateForAge(6), Block.UPDATE_CLIENTS);
            var meal = new ItemStack(Items.BONE_MEAL);
            test.assertTrue(BoneMealItem.applyBonemeal(meal, world, pos, null)
                    && meal.isEmpty() && crop.isMaxAge(world.getBlockState(pos)), "winter growth failed");
            var nbt = world.getChunkAt(pos).writeAttachmentsToNBT(world.registryAccess());
            var key = Integer.toString(pos.getY() << 8 | (pos.getX() & 15) << 4 | (pos.getZ() & 15));
            var entry = nbt.getCompound(MOD_ID + ":crop_seasons").getCompound(key);
            test.assertTrue(entry.getInt("percent") == 80, "no winter maturity record");
            world.setDayTime(112L * 24000 + 6000);
            world.destroyBlock(pos, true);
            var drops = world.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1));
            int herbs = drops.stream().map(ItemEntity::getItem).filter(s -> s.is(FieldMedicine.YARROW.get()))
                    .mapToInt(ItemStack::getCount).sum();
            test.assertTrue(herbs == (entry.getInt("roll") < 60 ? 2 : 1)
                    && drops.stream().anyMatch(e -> e.getItem().is(FieldMedicine.SEEDS.get())),
                    "spring rerolled mature yield or lost the planting seed");
            drops.forEach(ItemEntity::discard);
        } finally {
            test.setBiome(old);
            world.setDayTime(previous);
        }
        test.succeed();
    }

    @GameTest(template = "empty", batch = "field_medicine")
    public static void splintAndDressing(GameTestHelper test) {
        var world = test.getLevel();
        var splint = craft(world, Items.STICK, Items.STICK, Materials.PLANT_FIBER.get(), Materials.PLANT_FIBER.get());
        var herbs = craft(world, Trauma.BANDAGE.get(), FieldMedicine.YARROW.get(), FieldMedicine.YARROW.get(), FieldMedicine.YARROW.get());
        test.assertTrue(splint.is(FieldMedicine.SPLINT.get()) && herbs.is(FieldMedicine.DRESSING.get()),
                "field supplies collided with starter recipes");
        var profile = new GameProfile(UUID.randomUUID(), "HerbalTest");
        var cookie = new CommonListenerCookie(profile, 0, ClientInformation.createDefault(), false, ConnectionType.NEOFORGE);
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        var p = new ServerPlayer(world.getServer(), world, profile, cookie.clientInformation());
        world.getServer().getPlayerList().placeNewPlayer(connection, p, cookie);
        try {
            p.setGameMode(GameType.SURVIVAL);
            p.setPos(test.absolutePos(new BlockPos(2, 1, 2)).getBottomCenter());
            p.getInventory().clearContent();
            p.setItemInHand(MAIN_HAND, splint.copy());
            p.setItemInHand(OFF_HAND, herbs);
            var state = PlayerState.vitals(p);
            state.putFloat("hp_chest", 1);
            state.putFloat("hp_right_leg", 0);
            state.putFloat("water", 1);
            test.assertTrue(!Care.apply(p, 5, p.getInventory().selected), "stale bandage click spent a splint");
            p.getMainHandItem().use(world, p, MAIN_HAND);
            p.getMainHandItem().use(world, p, MAIN_HAND);
            test.assertTrue(!Trauma.legDisabled(p) && Trauma.hp(p, 5) == 1 && Trauma.hp(p, 1) == 1
                    && Care.remaining(p, 5) == 3 && MedicalSupplies.usesLeft(p.getMainHandItem()) == 2,
                    "splint treated chest, double spent or left the limb disabled");
            state.putFloat("hp_left_arm", 0);
            state.putFloat("hp_right_arm", 0);
            p.getOffhandItem().use(world, p, OFF_HAND);
            test.assertTrue(p.isUsingItem() && Care.remaining(p, 1) == 0, "dressing skipped charge");
            for (int n = 1; n <= 32; n++) { p.tickCount = n; p.doTick(); }
            test.assertTrue(MedicalSupplies.usesLeft(p.getOffhandItem()) == 2 && Care.remaining(p, 1) == 9,
                    "unable to treat critical chest with disabled arms");
            for (int i = 1; i <= 8; i++) {
                p.tickCount = 40 + i * 20;
                Trauma.recover(new PlayerTickEvent.Post(p));
            }
            test.assertTrue(Trauma.hp(p, 1) == 10 && Trauma.hp(p, 5) == 4 && Trauma.armsDisabled(p),
                    "paid treatment spilled into untreated wounds");
            state.putFloat("hp_head", 0);
            p.getMainHandItem().use(world, p, MAIN_HAND);
            test.assertTrue(Trauma.hp(p, 0) == 0 && MedicalSupplies.usesLeft(p.getMainHandItem()) == 2,
                    "splint bypassed fatal injury");
        } finally {
            p.disconnect();
            world.getServer().getPlayerList().remove(p);
        }
        test.succeed();
    }
}
