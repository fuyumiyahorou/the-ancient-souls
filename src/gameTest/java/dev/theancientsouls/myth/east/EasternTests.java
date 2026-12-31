package dev.theancientsouls.myth.east;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.expedition.BossIdentities;
import dev.theancientsouls.expedition.DelveBattlePressure;
import dev.theancientsouls.expedition.SoulSeals;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.myth.MythAltars;
import dev.theancientsouls.myth.east.EasternMyths.Kind;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.myth.east.EasternMyths.Kind.*;
import static dev.theancientsouls.myth.east.EasternMyths.SITE;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class EasternTests {
    private static final String BATCH="eastern_myths";
    private static final String HUNT=MOD_ID+":hunt_participation";

    private static final class Visitor implements AutoCloseable {
        final ServerPlayer p;
        final EmbeddedChannel channel;
        Visitor(ServerLevel level,String name) {
            var profile=new GameProfile(UUID.randomUUID(),name);
            var cookie=new CommonListenerCookie(profile,0,ClientInformation.createDefault(),false,ConnectionType.NEOFORGE);
            var connection=new Connection(PacketFlow.SERVERBOUND);
            channel=new EmbeddedChannel(connection);
            NetworkRegistry.configureMockConnection(connection);
            p=new ServerPlayer(level.getServer(),level,profile,cookie.clientInformation());
            level.getServer().getPlayerList().placeNewPlayer(connection,p,cookie);
            p.setGameMode(GameType.SURVIVAL);
            p.getInventory().clearContent();
        }
        @Override public void close() {
            p.disconnect();
            p.serverLevel().getServer().getPlayerList().remove(p);
            channel.finishAndReleaseAll();
        }
    }

    private static BlockPos center(GameTestHelper t) {
        var p=t.absolutePos(new BlockPos(16,4,16)).atY(130);
        return p.offset(8-(p.getX()&15),0,8-(p.getZ()&15));
    }

    @GameTest(template="den_site",batch="myth_altars")
    public static void candleDragonRematchCostsOneShard(GameTestHelper t) {
        var level=t.getLevel();
        var c=center(t);
        var floor=c.below();
        var home=c.above(2);
        var chunk=level.getChunkAt(c);
        var old=level.getBlockState(floor);
        var data=EasternTerritory.create(ZHU,home);
        var id=UUID.randomUUID();
        t.assertTrue(chunk.getExistingDataOrNull(SITE.get())==null,"occupied test site");
        try (var visitor=new Visitor(level,"Rematch")) {
            chunk.setData(SITE.get(),data);
            var p=visitor.p;
            level.setBlock(floor,Blocks.STONE.defaultBlockState(),2);
            p.setPos(c.south(2).getBottomCenter());
            p.setShiftKeyDown(true);
            p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.AMETHYST_SHARD,3));
            var hit=new BlockHitResult(floor.getCenter(),Direction.UP,floor,false);
            Runnable click=()->MythAltars.use(new PlayerInteractEvent.RightClickBlock(p,InteractionHand.MAIN_HAND,floor,hit));
            click.run();
            t.assertTrue(!data.contains("Resident") && p.getMainHandItem().getCount()==3,"skipped first fight");
            data.putUUID("Resident",id);
            EasternTerritory.defeat(data,ZHU,home,id,level.getGameTime());
            click.run();
            t.assertTrue(data.getBoolean("Spent") && p.getMainHandItem().getCount()==3,"ignored cooldown");
            data.putLong("Ready",level.getGameTime());
            level.setBlock(home,Blocks.STONE.defaultBlockState(),2);
            click.run();
            t.assertTrue(data.getBoolean("Spent") && p.getMainHandItem().getCount()==3,"blocked fight charged");
            level.setBlock(home,Blocks.AIR.defaultBlockState(),2);
            click.run();
            t.assertTrue(data.hasUUID("Resident") && p.getMainHandItem().getCount()==2,"failed to reopen");
            var bossId=data.getUUID("Resident");
            click.run();
            t.assertTrue(bossId.equals(data.getUUID("Resident")) && p.getMainHandItem().getCount()==2,
                    "duplicate spawn or repeat charge");
        } finally {
            if (data.hasUUID("Resident") && level.getEntity(data.getUUID("Resident")) instanceof EasternBeast beast)
                beast.discard();
            chunk.removeData(SITE.get());
            level.setBlock(floor,old,2);
            level.setBlock(home,Blocks.AIR.defaultBlockState(),2);
        }
        t.succeed();
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void fiveHabitatsAndStoredVacancies(GameTestHelper t) {
        var level=t.getLevel();
        var c=center(t);
        var chunk=level.getChunkAt(c);
        var old=chunk.getExistingDataOrNull(SITE.get());
        t.assertTrue(old==null && !EasternFeature.fresh(chunk,5),"existing chunk qualified");
        try {
            for (var kind:Kind.values()) {
                chunk.removeData(SITE.get());
                for (var p:BlockPos.betweenClosed(c.offset(-4,-1,-4),c.offset(4,15,4))) {
                    var block=p.getY()<c.getY()?kind.aquatic()?Blocks.GRAVEL:kind==ZHU?Blocks.STONE:Blocks.GRASS_BLOCK
                            :kind.aquatic()?Blocks.WATER:Blocks.AIR;
                    level.setBlock(p,block.defaultBlockState(),2);
                }
                t.assertTrue(EasternFeature.install(level,c,kind) && !EasternFeature.install(level,c,kind),
                        "habitat missing or overwritten "+kind);
                if (kind==PHOENIX) {
                    t.assertTrue(level.getBlockState(c.above(10)).is(Blocks.HAY_BLOCK),"nest");
                    for (int i=0;i<=10;i++) {
                        var step=c.offset(i<3?-i:i<=9?-3:-2,i,i<3?3:Math.max(-3,6-i));
                        t.assertTrue(level.getBlockState(step).isSolid() && level.isEmptyBlock(step.above())
                                && level.isEmptyBlock(step.above(2)),"blocked nest step "+i);
                    }
                }
                if (kind==XUANWU) t.assertTrue(level.getBlockState(c.offset(3,3,3)).is(Blocks.SEA_LANTERN),"ruin");
                if (kind==ZHU) t.assertTrue(level.getBlockState(c.offset(3,5,3)).is(Blocks.SHROOMLIGHT)
                        && level.isEmptyBlock(c.above(2)),"blocked flight lane");
                var saved=chunk.getExistingDataOrNull(SITE.get()).copy();
                var home=BlockPos.of(saved.getLong("Home"));
                var id=UUID.randomUUID();
                saved.putUUID("Resident",id);
                t.assertTrue(!EasternTerritory.defeat(saved,kind,home,UUID.randomUUID(),100)
                        && EasternTerritory.defeat(saved,kind,home,id,100)
                        && !EasternTerritory.defeat(saved,kind,home,id,100),"claim "+kind);
                var reload=saved.copy();
                if (kind==ZHU || kind==XUANWU) t.assertTrue(!EasternTerritory.ready(reload,Long.MAX_VALUE)
                        && reload.getLong("Ready")==24100,"automatic respawn or missing altar cooldown");
                else t.assertTrue(!EasternTerritory.ready(reload,99+kind.cooldown)
                        && EasternTerritory.ready(reload,100+kind.cooldown),"cooldown "+kind);
                var other=EasternTerritory.create(kind,home.east(16));
                t.assertTrue(EasternTerritory.ready(other,100),"different site inherited victory");
            }
        } finally {
            chunk.removeData(SITE.get());
            for (var p:BlockPos.betweenClosed(c.offset(-4,-1,-4),c.offset(4,15,4))) level.setBlock(p,Blocks.AIR.defaultBlockState(),2);
        }
        t.succeed();
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void allFiveNeutralGiftsAndRecipes(GameTestHelper t) {
        var level=t.getLevel();
        var c=center(t);
        var chunk=level.getChunkAt(c);
        t.assertTrue(!chunk.hasData(SITE.get()),"fixture collision");
        try (var user=new Visitor(level,"EastGifts")) {
            var p=user.p;
            p.setPos(c.east(3).getBottomCenter());
            p.setShiftKeyDown(true);
            for (var k:Kind.values()) {
                var mob=k.type().create(level);
                mob.bind(c);
                mob.setPos(c.getBottomCenter());
                var site=EasternTerritory.create(k,c);
                site.putUUID("Resident",mob.getUUID());
                chunk.setData(SITE.get(),site);
                var identity=BossIdentities.of(mob);
                t.assertTrue(identity!=null && identity.id().equals(k.id) && !identity.apex()
                        && Affinity.MYTH.matches(mob) && Affinity.AQUATIC.matches(mob)==k.aquatic()
                        && Affinity.NATURE.matches(mob)==(k==TIGER) && mob.canBreatheUnderwater()==k.aquatic(),"identity "+k);
                var enemy=EntityType.ZOMBIE.create(level);
                mob.setTarget(p);
                t.assertTrue(!mob.hurt(level.damageSources().generic(),8)
                        && !mob.hurt(level.damageSources().mobAttack(enemy),8) && !mob.fighting()
                        && mob.getTarget()==null && !mob.canAttack(p) && !p.startRiding(mob),"unprovoked "+k);
                p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(k.offering,3));
                t.assertTrue(mob.mobInteract(p,InteractionHand.MAIN_HAND).consumesAction()
                        && !mob.mobInteract(p,InteractionHand.MAIN_HAND).consumesAction()
                        && p.getInventory().countItem(k.shed.get())==1 && p.getInventory().countItem(k.trophy.get())==0
                        && !mob.fighting() && !mob.getPersistentData().contains(HUNT),"gift "+k);
                var shed=k.shed.get().getDefaultInstance();
                var string=Items.STRING.getDefaultInstance();
                var grid=CraftingInput.of(3,3,List.of(string,ItemStack.EMPTY,string,shed,ItemStack.EMPTY,shed,
                        ItemStack.EMPTY,k.trophy.get().getDefaultInstance(),ItemStack.EMPTY));
                var recipe=level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,grid,level).orElseThrow().value();
                t.assertTrue(recipe.assemble(grid,level.registryAccess()).is(k.pendant.get()),"pendant "+k);
            }
        } finally {
            chunk.removeData(SITE.get());
        }
        t.succeed();
    }

    @GameTest(template="den_site",batch=BATCH)
    public static void phoenixReturnRebirthAndSingleReward(GameTestHelper t) {
        var level=t.getLevel();
        var c=center(t);
        var chunk=level.getChunkAt(c);
        var area=new AABB(c).inflate(6);
        t.assertTrue(!chunk.hasData(SITE.get()),"fixture collision");
        try (var ledger=new DelveBattlePressure(level); var first=new Visitor(level,"EastFirst");
             var later=new Visitor(level,"EastLater")) {
            var a=first.p;
            var b=later.p;
            a.setPos(c.east(4).getBottomCenter());
            b.setPos(c.west(3).getBottomCenter());
            chunk.setData(SITE.get(),EasternTerritory.create(PHOENIX,c));
            var boss=EasternTerritory.wake(level,chunk,c,PHOENIX);
            t.assertTrue(boss!=null && EasternTerritory.wake(level,chunk,c,PHOENIX)==null,"duplicate");
            var source=level.damageSources().playerAttack(a);
            long now=level.getGameTime();
            t.assertTrue(boss.hurt(source,8),"player could not provoke");
            boss.advance(level);
            t.assertTrue(boss.getTarget()==b && boss.canAttack(a) && boss.canAttack(b)
                    && boss.getPersistentData().getCompound(HUNT).getList("Players",Tag.TAG_COMPOUND).size()==1,
                    "shared aggro or false participation");
            float hp=boss.getHealth();
            a.setPos(c.east(22).getBottomCenter());
            b.setPos(c.west(22).getBottomCenter());
            for (int i=0;i<259;i++) boss.advance(level);
            b.setPos(c.west(3).getBottomCenter());
            boss.advance(level);
            t.assertTrue(boss.getHealth()==hp && boss.getTarget()==b,"early reset");
            b.setPos(c.west(22).getBottomCenter());
            for (int i=0;i<259;i++) boss.advance(level);
            t.assertTrue(boss.getHealth()==hp,"return did not restart grace");
            boss.advance(level);
            t.assertTrue(boss.getHealth()>hp && boss.getHealth()<boss.getMaxHealth(),"instant eastern reset");
            for (int i=0;i<100;i++) boss.advance(level);
            t.assertTrue(!boss.fighting() && boss.getHealth()==boss.getMaxHealth()
                    && !boss.getPersistentData().contains(HUNT) && EasternTerritory.current(boss),"reset");
            a.setPos(c.east(4).getBottomCenter());
            for (int round=0;round<2;round++) {
                boss.invulnerableTime=0;
                t.assertTrue(boss.hurt(source,9999) && boss.burning() && boss.reborn() && boss.isAlive()
                        && !boss.hurt(source,9999) && WorldPressure.bossCount(level)==(round==0?0:1)
                        && EasternTerritory.current(boss),"premature settlement");
                for (int tick=0;tick<10;tick++) boss.advance(level);
                var tag=boss.saveWithoutId(new CompoundTag());
                boss.discard();
                boss=PHOENIX.type().create(level);
                boss.load(tag);
                t.assertTrue(level.addFreshEntity(boss) && boss.burning() && boss.fighting(),"transition reload");
                for (int tick=10;tick<EasternBeast.FIRE;tick++) boss.advance(level);
                t.assertTrue(!boss.burning() && boss.reborn() && boss.getHealth()==boss.getMaxHealth()
                        && boss.getPersistentData().contains(HUNT),"second phase");
                boss.invulnerableTime=0;
                t.assertTrue(boss.hurt(source,9999) && boss.isDeadOrDying() && WorldPressure.bossCount(level)==1,
                        "final settlement");
                EasternGifts.award(boss);
                int trophies=level.getEntitiesOfClass(ItemEntity.class,area,item->item.getItem().is(PHOENIX.trophy.get())).size();
                t.assertTrue(trophies==round+1 && level.getEntitiesOfClass(ItemEntity.class,area,
                        e->e.getItem().is(SoulSeals.forDimension(Level.OVERWORLD))).isEmpty(),"trophies or seal");
                var data=chunk.getExistingDataOrNull(SITE.get()).copy();
                t.assertTrue(!EasternTerritory.ready(data,now),"vacancy delay");
                if (round==0) {
                    boss.discard();
                    data.putLong("Ready",now);
                    chunk.setData(SITE.get(),data);
                    boss=EasternTerritory.wake(level,chunk,c,PHOENIX);
                    t.assertTrue(boss!=null && !boss.reborn() && !boss.fighting(),"nest vacancy");
                }
            }
        } finally {
            chunk.removeData(SITE.get());
            level.getEntitiesOfClass(Entity.class,area,e->e instanceof EasternBeast || e instanceof ItemEntity
                    || e instanceof dev.theancientsouls.souls.SoulOrb).forEach(Entity::discard);
        }
        t.succeed();
    }
}
