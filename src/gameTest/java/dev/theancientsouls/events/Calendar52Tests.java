package dev.theancientsouls.events;

import dev.theancientsouls.events.EventTestsFixture.Participant;
import dev.theancientsouls.guide.Milestone;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class Calendar52Tests {
    @GameTest(template="empty",batch="moon_52")
    public static void moonLateArrivalAndRewind(GameTestHelper t) {
        try (var f=new EventTestsFixture(t,EventKind.HUNT);var witness=new Participant(f,"First52")) {
            f.time(55*24000L+16000);
            BloodMoon.step(f.world);
            int alerts=witness.alerts;
            t.assertTrue(alerts>0 && !BloodMoon.notifyOnce(witness,55,true),"first night missing");
            try (var guest=new Participant(f,"Guest52")) {
                int baseline=guest.alerts;
                BloodMoon.step(f.world);
                t.assertTrue(!BloodMoon.notifyOnce(guest,55,true) && guest.alerts==baseline
                        && witness.alerts==alerts,"late witness missed status or replayed global alarm");
                f.time(27*24000L+4000);
                BloodMoon.step(f.world);
                t.assertTrue(!BloodMoon.notifyOnce(guest,27,false),"rewound morning not announced");
                f.time(27*24000L+15000);
                BloodMoon.step(f.world);
                t.assertTrue(!BloodMoon.notifyOnce(guest,27,true) && !BloodMoon.notifyOnce(witness,27,true)
                        && f.data().moonStart==55 && guest.alerts==baseline && witness.alerts==alerts,
                        "rewind lost personal update or duplicated global warning");
            }
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="snow_52")
    public static void filledMeltwaterCountsBeforeDrinking(GameTestHelper t) {
        try (var f=new EventTestsFixture(t,EventKind.HUNT);var p=new Participant(f,"Melt52")) {
            var fire=f.pos.east(2);
            f.block(fire,Blocks.CAMPFIRE);
            var empty=BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(MOD_ID,"flask"));
            var clean=BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(MOD_ID,"clean_water"));
            p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(empty));
            p.getInventory().setItem(9,new ItemStack(Items.SNOWBALL,3));
            var hit=new BlockHitResult(fire.getCenter().add(0,-.06,0),Direction.UP,fire,false);
            p.gameMode.useItemOn(p,f.world,p.getMainHandItem(),InteractionHand.MAIN_HAND,hit);
            t.assertTrue(!Milestone.WATER.done(p) && p.getMainHandItem().is(empty)
                    && p.getInventory().countItem(Items.SNOWBALL)==3,"short payment gave progress");
            p.getInventory().setItem(10,new ItemStack(Items.SNOWBALL));
            p.gameMode.useItemOn(p,f.world,p.getMainHandItem(),InteractionHand.MAIN_HAND,hit);
            t.assertTrue(Milestone.WATER.done(p) && !Milestone.CLEAN.done(p) && p.getMainHandItem().is(clean)
                    && p.getInventory().countItem(Items.SNOWBALL)==0,"melted flask was not a water source");
        }
        t.succeed();
    }
}
