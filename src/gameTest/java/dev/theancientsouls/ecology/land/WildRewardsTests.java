package dev.theancientsouls.ecology.land;

import dev.theancientsouls.bestiary.Bestiary;
import dev.theancientsouls.ecology.land.LandPredators.Kind;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class WildRewardsTests {
    @GameTest(template="empty",batch="wild_rewards_53")
    public static void finalVariantsHaveOneBonusAndSeparateJournalEntries(GameTestHelper t) {
        var level=t.getLevel();
        var p=t.makeMockPlayer(GameType.SURVIVAL);
        for (var kind:Kind.values()) {
            if (!kind.hasRelentless()) continue;
            String food=switch(kind) {
                case BOAR -> "boar_meat";
                case BEETLE -> "beetle_grub";
                case LIZARD -> "frill_meat";
                default -> throw new AssertionError("Missing variant "+kind);
            };
            var mob=kind.type().create(level);
            mob.becomeRelentless();
            var saved=kind.type().create(level);
            saved.load(mob.saveWithoutId(new CompoundTag()));
            t.assertTrue(saved.relentless() && Bestiary.of(saved)==Bestiary.byId(kind.id+"_relentless")
                    && Bestiary.of(saved)!=null, "journal after reload "+kind);
            var table=level.getServer().reloadableRegistries().getLootTable(kind.type().getDefaultLootTable());
            for (boolean burning:new boolean[]{false,true}) {
                if (burning) saved.setRemainingFireTicks(20);
                var expected=net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(
                        ResourceLocation.fromNamespaceAndPath(MOD_ID,(burning?"cooked_":"")+food)).orElseThrow();
                for (boolean player:new boolean[]{true,false}) {
                    var params=new LootParams.Builder(level).withParameter(LootContextParams.THIS_ENTITY,saved)
                            .withParameter(LootContextParams.ORIGIN,saved.position())
                            .withParameter(LootContextParams.DAMAGE_SOURCE,player?p.damageSources().playerAttack(p):p.damageSources().generic());
                    if (player) params.withParameter(LootContextParams.LAST_DAMAGE_PLAYER,p);
                    var loot=table.getRandomItems(params.create(LootContextParamSets.ENTITY),77L);
                    t.assertTrue(loot.size()==(player?3:1) &&
                            loot.stream().filter(s->s.is(expected)).count()==(player?2:1),
                            "bonus, cook or participation mismatch "+kind+" "+loot);
                }
            }
        }
        t.succeed();
    }
}
