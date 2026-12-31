package dev.theancientsouls.souls;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.TheAncientSouls;
import dev.theancientsouls.core.PlayerState;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.inventory.BrewingStandMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BrewingSkillTests {
    private static FakePlayer viewer(GameTestHelper test, BrewingStandBlockEntity stand, int level, int perk) {
        var player = new FakePlayer(test.getLevel(), new GameProfile(UUID.randomUUID(), "Brewer" + level));
        player.setPos(stand.getBlockPos().east().getBottomCenter());
        PlayerState.setSkill(player, "enchanting", level);
        PlayerState.setPerk(player, "enchanting", perk);
        player.containerMenu = stand.createMenu(1, player.getInventory(), player);
        return player;
    }

    @GameTest(template = "empty", batch = "skill_brewing")
    public static void strongestViewerMatchesPreview(GameTestHelper test) {
        var level = test.getLevel();
        test.runAfterDelay(20 - level.getGameTime() % 20, () -> {
            var pos = test.absolutePos(new BlockPos(2, 1, 2));
            level.setBlockAndUpdate(pos, Blocks.BREWING_STAND.defaultBlockState());
            var stand = (BrewingStandBlockEntity) level.getBlockEntity(pos);
            stand.setItem(0, PotionContents.createItemStack(Items.POTION, Potions.WATER));
            stand.setItem(3, new ItemStack(Items.NETHER_WART));
            stand.setItem(4, new ItemStack(Items.BLAZE_POWDER));
            BrewingStandBlockEntity.serverTick(level, pos, level.getBlockState(pos), stand);
            var novice = viewer(test, stand, 2, 0);
            var expert = viewer(test, stand, 8, 5);
            var menu = (BrewingStandMenu) expert.containerMenu;
            var preview = SkillPreview.of(expert, 7).changes().stream().filter(c -> c.key().equals("brew"))
                    .findFirst().orElseThrow();
            test.assertTrue(preview.before() == 12 && preview.after() == 13 && menu.getBrewingTicks() == 400,
                    "wrong brewing preview or vanilla start");
            Specialties.brew(new PlayerTickEvent.Post(novice));
            test.assertTrue(menu.getBrewingTicks() == 399, "first viewer failed to advance brew");
            Specialties.brew(new PlayerTickEvent.Post(expert));
            Specialties.brew(new PlayerTickEvent.Post(novice));
            Specialties.brew(new PlayerTickEvent.Post(expert));
            test.assertTrue(menu.getBrewingTicks() == 400 - preview.before(), "viewers stacked bonuses");
            for (int i = 0; i < 400 - preview.before(); i++) {
                BrewingStandBlockEntity.serverTick(level, pos, level.getBlockState(pos), stand);
            }
            test.assertTrue(menu.getBrewingTicks() == 0 && stand.getItem(3).isEmpty()
                    && stand.getItem(0).get(DataComponents.POTION_CONTENTS).is(Potions.AWKWARD),
                    "accelerated brew did not complete through the vanilla recipe");
            test.succeed();
        });
    }
}
