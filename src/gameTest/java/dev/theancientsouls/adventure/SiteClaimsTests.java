package dev.theancientsouls.adventure;

import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class SiteClaimsTests {
    private static SiteClaims load(CompoundTag tag) {
        var ledger=new SiteClaims("Sites","Owner") {};
        ledger.readClaims(tag);
        return ledger;
    }

    @GameTest(template="empty",batch="site_rematch")
    public static void legacyClearsAndSinglePaidRematch(GameTestHelper t) {
        var level=t.getLevel();
        var at=t.absolutePos(new BlockPos(1,1,1));
        level.setBlock(at,Blocks.END_STONE_BRICKS.defaultBlockState(),2);
        var home=at.above();
        var key=home.atY(0); // Some ledgers identify an arena by its column.
        var owner=UUID.randomUUID();
        var old=load(new CompoundTag());
        t.assertTrue(old.reserve(key,owner) && old.finish(key,owner,true,10),"initial clear");
        var data=old.save(new CompoundTag(),level.registryAccess());
        data.getList("Sites",Tag.TAG_COMPOUND).getCompound(0).remove("Ready");
        var ledger=load(data);
        var p=new FakePlayer(level,new GameProfile(UUID.randomUUID(),"SiteGuest"));
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(home.east().getBottomCenter());
        p.setShiftKeyDown(true);
        p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.AMETHYST_SHARD,3));
        var hit=new BlockHitResult(at.getCenter(),Direction.UP,at,false);
        var click=new PlayerInteractEvent.RightClickBlock(p,InteractionHand.MAIN_HAND,at,hit);
        ledger.rematch(click,home,key,Items.AMETHYST_SHARD,()->null);
        t.assertTrue(click.isCanceled() && p.getMainHandItem().getCount()==3 && ledger.cleared(key)
                && !ledger.available(key),"blocked deployment lost payment or clear");
        var mob=EntityType.COW.create(level);
        mob.setPos(home.getBottomCenter());
        try {
            Runnable offer=()->ledger.rematch(new PlayerInteractEvent.RightClickBlock(p,InteractionHand.MAIN_HAND,at,hit),
                    home,key,Items.AMETHYST_SHARD,()->ledger.enter(level,key,"Home",mob)?mob:null);
            offer.run();
            offer.run();
            t.assertTrue(mob.isAddedToLevel() && !ledger.available(key) && ledger.cleared(key)
                    && p.getMainHandItem().getCount()==2,"simultaneous requests or missing paid rematch");
            var active=load(ledger.save(new CompoundTag(),level.registryAccess()));
            t.assertTrue(!active.finish(key,owner,true,50) && active.finish(key,mob.getUUID(),true,50)
                    && !active.finish(key,mob.getUUID(),true,50),"duplicate rematch settlement");
            var settled=load(active.save(new CompoundTag(),level.registryAccess()));
            int[] attempts={0};
            for (long time:new long[]{24049,24050}) {
                settled.reopen(key,time,()->{ attempts[0]++; return null; });
                t.assertTrue(attempts[0]==(time==24050?1:0) && settled.cleared(key) && !settled.available(key),
                        "saved rematch cooldown "+time);
            }
        } finally {
            mob.discard();
        }
        t.succeed();
    }
}
