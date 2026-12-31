package dev.theancientsouls.expedition;

import dev.theancientsouls.myth.west.beasts.WesternBeasts.Kind;
import dev.theancientsouls.myth.west.beasts.WesternBoss;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class WesternLedgerTests {
    @GameTest(template="site",batch="western_ledger",timeoutTicks=300)
    public static void repeatSealsAndUniqueMaterials(GameTestHelper t) {
        var world=t.getLevel();
        var nether=world.getServer().getLevel(Level.NETHER);
        var under=new BlockPos(8,224,8);
        var above=t.absolutePos(new BlockPos(8,2,8));
        t.startSequence().thenWaitUntil(()->{
            var chunk=new ChunkPos(under);
            nether.getChunkSource().addRegionTicket(TicketType.POST_TELEPORT,chunk,0,-1);
            nether.getChunkAt(under);
            t.assertTrue(nether.areEntitiesLoaded(chunk.toLong()),"waiting for underworld");
        }).thenExecute(()->{
            var data=world.getDataStorage();
            var old=WorldPressure.data(world);
            var ledger=new PressureData();
            ledger.visit(Level.NETHER);
            ledger.visit(Level.END);
            for (int i=0;i<6;i++) ledger.record("boss","elder_"+i,5);
            data.set(WorldPressure.KEY,ledger);
            WorldPressure.refresh(world);
            var rule=world.getGameRules().getRule(GameRules.RULE_DOMOBLOOT);
            boolean original=rule.get();
            try (var player=new HuntCreditTests.Visitor(world,"WestHunter")) {
                t.assertTrue(WorldPressure.stage(world)>=4,"fixture pressure");
                var materials=new java.util.HashSet<String>();
                for (var kind:Kind.values()) {
                    boolean hell=kind==Kind.CERBERUS;
                    boolean apex=hell || kind==Kind.LEVIATHAN;
                    int grade=apex?5:kind==Kind.CHIMERA || kind==Kind.CYCLOPS?3:4;
                    var level=hell?nether:world;
                    var site=hell?under:above;
                    if(hell) player.move(nether,site.south(4));
                    else player.p.setPos(site.south(4).getBottomCenter());
                    var box=new AABB(site).inflate(11);
                    var keep=Set.copyOf(level.getEntitiesOfClass(ItemEntity.class,box));
                    String material=switch(kind) {
                        case CHIMERA->"ember_mane"; case HYDRA->"hydra_fang"; case LEVIATHAN->"abyssal_scute";
                        case CYCLOPS->"cyclops_lens"; case MEDUSA->"gorgon_opal"; case MINOTAUR->"maze_horn";
                        case KRAKEN->"ink_pearl"; case CERBERUS->"styx_chain";
                    };
                    t.assertTrue(materials.add(material),"duplicate relic "+kind);
                    for(int i=0;i<3;i++) {
                        rule.set(i!=1,world.getServer());
                        var boss=WesternBoss.create(level,site,kind.id,true);
                        t.assertTrue(level.addFreshEntity(boss),"cannot place "+kind);
                        var identity=BossIdentities.of(boss);
                        t.assertTrue(identity!=null && identity.apex()==apex && identity.weight()==grade
                                && identity.id().equals(kind.id),"identity "+kind);
                        boss.hurt(level.damageSources().playerAttack(player.p),20);
                        boss.invulnerableTime=0;
                        boss.hurt(level.damageSources().fall(),10000);
                        var records=ledger.save(new CompoundTag(),world.registryAccess()).getCompound("boss");
                        t.assertTrue(boss.isDeadOrDying() && records.size()==7+kind.ordinal()
                                && records.getInt(kind.id)==grade,"wrong first kill "+kind+" "+i+" "+records);
                        var drops=level.getEntitiesOfClass(ItemEntity.class,box,e->!keep.contains(e));
                        long seals=drops.stream().filter(e->e.getItem().is(SoulSeals.forDimension(level.dimension())))
                                .mapToInt(e->e.getItem().getCount()).sum();
                        long parts=drops.stream().filter(e->BuiltInRegistries.ITEM.getKey(e.getItem().getItem())
                                .getPath().equals(material)).mapToInt(e->e.getItem().getCount()).sum();
                        long books=drops.stream().filter(e->e.getItem().is(Items.ENCHANTED_BOOK)).count();
                        t.assertTrue(seals==(apex && i!=1?1:0) && parts==(i==1?0:2) && books==(i==1?0:1),
                                "western rewards "+kind+" "+i+" "+drops);
                        drops.forEach(ItemEntity::discard);
                        boss.discard();
                    }
                }
            } finally {
                rule.set(original,world.getServer());
                data.set(WorldPressure.KEY,old);
                WorldPressure.refresh(world);
            }
        }).thenSucceed();
    }
}
