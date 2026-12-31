package dev.theancientsouls.core;

import dev.theancientsouls.potential.AllocationRequest;
import dev.theancientsouls.potential.Potential;
import dev.theancientsouls.trauma.Trauma;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

/** Keep inputs identical for the pre/post balance runs. Only the cooldown clock is advanced manually. */
@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class CrystalSupplyTests {
    @GameTest(template="empty",batch="crystal_supply")
    public static void fullStackAfterMastery(GameTestHelper t) {
        try (var p=new Survivor(t)) {
            PlayerState.setPerk(p,"potential",2);
            var inv=p.getInventory();
            int slot=14;
            for (int budget : List.of(24,64)) {
                if (budget==64) PlayerState.setPerk(p,"potential",3);
                inv.setItem(slot,Potential.CRYSTAL.toStack(budget));
                long before=Potential.spent(p);
                var costs=new ArrayList<Integer>();
                int left=budget;
                while (left>0) {
                    var request=AllocationRequest.capture(p,0,slot);
                    if (!request.handle(p)) break;
                    int remaining=inv.countItem(Potential.CRYSTAL.get());
                    t.assertTrue(remaining<left && !request.handle(p),"unpaid or replayed allocation");
                    costs.add(left-remaining);
                    left=remaining;
                    for (int i=0;i<10;i++) p.getCooldowns().tick();
                }
                t.assertTrue(inv.countItem(Potential.CRYSTAL.get())==left && Potential.spent(p)==before+costs.size()
                        && Potential.permanent(p,0)==Potential.spent(p) && !Potential.canAllocate(p,0)
                        && (budget==24 ? costs.size()==24 : !costs.isEmpty()),"allocation accounting");
                System.out.println("TAS_CRYSTAL_BUDGET stage="+Potential.stage(p)+" start="+before+" budget="+budget+
                        " paid="+(budget-left)+" points="+costs.size()+" left="+left+" headMax="+Trauma.max(p,0)+" costs="+costs);
            }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="crystal_supply")
    public static void chestSupply(GameTestHelper t) {
        var world=t.getLevel();
        var context=new LootParams.Builder(world).withParameter(LootContextParams.ORIGIN,BlockPos.ZERO.getCenter())
                .create(LootContextParamSets.CHEST);
        for (String name : List.of("dungeon_supplies","sunken_city","sky_crossing")) {
            var table=world.getServer().reloadableRegistries().getLootTable(ResourceKey.create(
                    Registries.LOOT_TABLE,ResourceLocation.fromNamespaceAndPath(MOD_ID,"chests/"+name)));
            int paid=0;
            var batches=new ArrayList<Integer>();
            for (long seed=1;seed<=1024;seed++) {
                int crystals=0,other=0;
                for (var stack : table.getRandomItems(context,seed)) {
                    if (stack.is(Potential.CRYSTAL.get())) crystals+=stack.getCount();
                    else if (!stack.isEmpty()) other++;
                }
                t.assertTrue(crystals<=1 && other>0,"invalid supply "+name+" seed "+seed);
                paid+=crystals;
                if (seed%128==0) batches.add(paid);
            }
            t.assertTrue(paid>0 && paid<1024,"absent or guaranteed supply "+name);
            System.out.println("TAS_CRYSTAL_LOOT table="+name+" seeds=1..1024 crystals="+paid+" rate="+(paid/1024.0)
                    +" cumulative128="+batches);
        }
        t.succeed();
    }
}
