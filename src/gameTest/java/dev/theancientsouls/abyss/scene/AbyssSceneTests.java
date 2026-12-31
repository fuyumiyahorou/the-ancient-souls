package dev.theancientsouls.abyss.scene;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.abyss.gate.AbyssGates;
import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.ecology.Elites;
import dev.theancientsouls.expedition.DelveBattlePressure;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.trauma.Trauma;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class AbyssSceneTests {
    private static final class MapSlice implements AbyssPlan.Sink {
        final Map<BlockPos,Block> blocks=new HashMap<>();
        final Map<BlockPos,Boolean> wards=new HashMap<>();
        final Set<String> inscriptions=new HashSet<>();
        int dx,dz,caches;

        @Override public void place(int x,int y,int z,Block block) {
            if (Math.abs(x)>39 || Math.abs(z)>87 || y< -6 || y>18 || ((x+8)>>4)!=dx || ((z+8)>>4)!=dz)
                throw new AssertionError("block outside scene slice "+x+" "+y+" "+z);
            blocks.put(new BlockPos(x,y,z),block);
        }
        @Override public void tablet(int x,int y,int z,String name) {
            place(x,y,z,Blocks.WARPED_WALL_SIGN);
            inscriptions.add(name);
        }
        @Override public void cache(int x,int z) { place(x,0,z,Blocks.BARREL); caches++; }
        @Override public void sentry(int x,int z,boolean cantor) {
            if (((x+8)>>4)!=dx || ((z+8)>>4)!=dz || wards.put(new BlockPos(x,0,z),cantor)!=null)
                throw new AssertionError("duplicate or foreign guard");
        }

        void draw(int x,int z,int hero) {
            dx=x;
            dz=z;
            AbyssPlan.draw(x,z,hero,this);
        }

        void clearance(int x,int z,int height) {
            if (!blocks.containsKey(new BlockPos(x,-1,z))) throw new AssertionError("gap at "+x+","+z);
            for (int y=0;y<height;y++) if (blocks.containsKey(new BlockPos(x,y,z)))
                throw new AssertionError("obstacle "+x+","+y+","+z);
        }
    }

    @GameTest(template="empty",batch="abyss_scene_plan")
    public static void eightCitiesAndTwoOpenArenas(GameTestHelper t) {
        var seals=new HashSet<Set<BlockPos>>();
        for (int hero=0;hero<8;hero++) {
            var grid=new MapSlice();
            for (int z=5;z>=-5;z--) for (int x=2;x>=-2;x--) grid.draw(x,z,hero);
            t.assertTrue(grid.inscriptions.equals(Set.of("history."+hero,"exodus","last"))
                    && grid.caches==2 && grid.wards.size()==4
                    && grid.wards.values().stream().filter(b->b).count()==2,"route content");
            grid.wards.keySet().forEach(p->grid.clearance(p.getX(),p.getZ(),3));
            var seal=new HashSet<BlockPos>();
            grid.blocks.forEach((pos,block)->{
                if (pos.getZ()==-61 && pos.getY()>0 && block==Blocks.CALCITE) seal.add(pos);
            });
            t.assertTrue(seal.size()>=8 && seals.add(seal),"duplicate city emblem "+hero);
            for (int x=-2;x<=2;x++) for (int z=-72;z<=48;z++) grid.clearance(x,z,4);
            for (int x=0;x<=30;x++) grid.clearance(x,-16,3);
            t.assertTrue(grid.blocks.get(new BlockPos(31,0,-16))==Blocks.CHISELED_DEEPSLATE
                    && grid.blocks.get(new BlockPos(31,1,-16))==Blocks.SEA_LANTERN,"altar lost its original pier");
            for (int z:new int[]{-53,19}) {
                int side=z<0?-1:1;
                grid.clearance(side*11,z,3);
                t.assertTrue(grid.blocks.get(new BlockPos(side*12,0,z))==Blocks.BARREL
                        && grid.blocks.containsKey(new BlockPos(side*12,6,z)),"uncovered cache");
            }
            t.assertTrue(grid.blocks.get(new BlockPos(0,8,77))==Blocks.SEA_LANTERN,"lost rift centre");
            for (int z=-71;z<=-69;z++) for (int x=-1;x<=1;x++)
                t.assertTrue(grid.blocks.get(new BlockPos(x,-1,z))==Blocks.REINFORCED_DEEPSLATE,"return pad");
            for (int center:new int[]{-16,48}) for (int x=-24;x<=24;x++) for (int z=-24;z<=24;z++)
                if (x*x+z*z<=576) grid.clearance(x,z+center,center<0?6:14);
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="abyss_scene",timeoutTicks=450)
    public static void suppliesAndWardAreNotReissued(GameTestHelper t) {
        if (!(t.getLevel().getServer() instanceof GameTestServer server)) throw new AssertionError("Requires GameTest world");
        var level=server.getLevel(AbyssGates.ABYSS);
        t.assertTrue(level!=null,"missing abyss");
        var origin=new BlockPos(49176,80,-49128);
        var middle=new ChunkPos(origin);
        var pieces=List.of(new ChunkPos(middle.x-1,middle.z-4),new ChunkPos(middle.x-1,middle.z-3),
                new ChunkPos(middle.x,middle.z-3),new ChunkPos(middle.x,middle.z+1));
        t.startSequence().thenWaitUntil(()->{
            for (var p:pieces) {
                level.getChunkSource().addRegionTicket(TicketType.POST_TELEPORT,p,2,-707);
                level.getChunk(p.x,p.z);
                t.assertTrue(level.areEntitiesLoaded(p.toLong()) && level.isPositionEntityTicking(p.getMiddleBlockPosition(80)),
                        "scene fixture to tick");
            }
        }).thenExecute(()->verify(t,level,origin,pieces)).thenSucceed();
    }

    private static void verify(GameTestHelper t,ServerLevel level,BlockPos origin,List<ChunkPos> pieces) {
        var grid=new MapSlice();
        var middle=new ChunkPos(origin);
        for (var p:pieces) {
            t.assertTrue(level.getChunk(p.x,p.z).getExistingDataOrNull(AbyssScene.BUILT.get())==null,"occupied city fixture");
            grid.draw(p.x-middle.x,p.z-middle.z,4);
        }
        for (var pos:grid.blocks.keySet()) t.assertTrue(level.isEmptyBlock(origin.offset(pos)),"occupied ruin");
        var area=AABB.encapsulatingFullBlocks(origin.offset(-16,-3,-72),origin.offset(7,7,23)).inflate(.9);
        try (var pressure=new DelveBattlePressure(level)) {
            for (var p:pieces) AbyssScene.build(level,origin,4,p);
            var tablet=(SignBlockEntity)level.getBlockEntity(origin.offset(-9,1,-62));
            var text=tablet.getFrontText().getMessage(0,false);
            t.assertTrue(tablet.isWaxed() && text.getContents() instanceof TranslatableContents tr
                    && tr.getKey().equals("scene."+MOD_ID+".history.4.0"),"unreadable broken oath");
            var barrel=(BarrelBlockEntity)level.getBlockEntity(origin.offset(-12,0,-53));
            t.assertTrue(barrel.getItem(11).is(Trauma.BANDAGE.get()) && barrel.getItem(11).getCount()==2,"missing supplies");
            barrel.clearContent();
            var guards=level.getEntitiesOfClass(AbyssWard.class,area);
            t.assertTrue(guards.size()==4 && guards.stream().allMatch(g->g.getPersistentData().getBoolean(Elites.ELITE)
                    && Affinity.CURSE.matches(g) && !g.getMainHandItem().isEmpty()),"missing ward, kit, affinity or elite marker");
            var first=guards.stream().filter(g->!g.cantor && g.getZ()<origin.getZ()).findFirst().orElseThrow();
            var second=guards.stream().filter(g->g.cantor && g.getZ()>origin.getZ()).findFirst().orElseThrow();
            var actor=new FakePlayer(level,new GameProfile(UUID.randomUUID(),"Remnant"));
            actor.setPos(origin.offset(0,0,-64).getBottomCenter());
            t.assertTrue(!first.canAttack(actor),"unsafe arrival");
            actor.setPos(origin.offset(0,0,13).getBottomCenter());
            t.assertTrue(!second.canAttack(actor),"second pair can engage before gate");
            actor.setPos(origin.offset(0,0,-51).getBottomCenter());
            t.assertTrue(first.canAttack(actor) && !second.canAttack(actor),"wrong guard zone");
            var saved=first.saveWithoutId(new CompoundTag());
            var initial=first.getMaxHealth();
            first.discard();
            WorldPressure.record(level.getServer().overworld(),"boss","abyss_scene_fixture",5);
            var restored=AbyssScene.VANGUARD.get().create(level);
            restored.load(saved);
            t.assertTrue(level.addFreshEntity(restored) && restored.getUUID().equals(first.getUUID())
                    && restored.canAttack(actor) && restored.getMaxHealth()>initial,"reloaded ward or inward scaling");
            double before=WorldPressure.adventurePoints(level);
            t.assertTrue(restored.hurt(actor.damageSources().playerAttack(actor),10000) && !restored.isAlive(),"ward death");
            restored.discard();
            for (var p:pieces) AbyssScene.build(level,origin,4,p);
            t.assertTrue(level.getBlockEntity(origin.offset(-12,0,-53))==barrel && barrel.isEmpty()
                    && level.getEntitiesOfClass(AbyssWard.class,area).size()==3
                    && WorldPressure.adventurePoints(level)==before,"duplicate supplies, ward or outward progression");
        } finally {
            level.getEntitiesOfClass(Entity.class,area).forEach(Entity::discard);
            for (var pos:grid.blocks.keySet()) level.setBlock(origin.offset(pos),Blocks.AIR.defaultBlockState(),
                    Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE);
            for (var p:pieces) {
                level.getChunk(p.x,p.z).removeData(AbyssScene.BUILT.get());
                level.getChunkSource().removeRegionTicket(TicketType.POST_TELEPORT,p,2,-707);
            }
        }
    }
}
