package dev.theancientsouls.materials;

import dev.theancientsouls.bestiary.Bestiary;
import dev.theancientsouls.ecology.RedcragDrake;
import dev.theancientsouls.expedition.DelveBattlePressure;
import dev.theancientsouls.expedition.ThreatLedger;
import dev.theancientsouls.expedition.Visitor;
import dev.theancientsouls.infernal.command.BoneMarshal;
import dev.theancientsouls.infernal.wild.InfernalWilds;
import dev.theancientsouls.myth.drakes.ElderTreasures;
import dev.theancientsouls.myth.drakes.ElementalDrakes;
import dev.theancientsouls.myth.mount.FlightMounts;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class DrakeCatalystsTests {
    private static final String BATCH="drake_catalysts";

    private static void check(GameTestHelper t,Mob mob,String id,Item item,int min,int max) {
        t.assertTrue(Bestiary.byId(id).drops().stream().anyMatch(s->s.is(item)),"missing bestiary material "+id);
        mob.getRandom().setSeed(5502L);
        int seen=0;
        for (int i=0;i<64;i++) {
            var stack=DrakeCatalysts.reward(mob);
            t.assertTrue(stack.is(item) && stack.getCount()>=min && stack.getCount()<=max,"wrong drop "+id+" "+stack);
            seen|=1<<(stack.getCount()-min);
        }
        t.assertTrue(seen==(1<<(max-min+1))-1,"missing yield "+id);
    }

    @GameTest(template="empty",batch=BATCH)
    public static void wildAndElderMaterials(GameTestHelper t) {
        var level=t.getLevel();
        var materials=List.of(Materials.FLAME_GLAND.get(),Materials.FROST_MARROW.get(),Materials.STORM_SAC.get());
        var fire=RedcragDrake.TYPE.get().create(level);
        check(t,fire,"redcrag_drake",materials.getFirst(),3,5);
        fire.bindNest(t.absolutePos(BlockPos.ZERO),true);
        check(t,fire,"deep_drake",materials.getFirst(),5,7);
        for (int i=0;i<3;i++) {
            var wild=i==0?fire:ElementalDrakes.wild(i,false).create(level);
            if (i!=0) check(t,wild,ElementalDrakes.SPECIES.get(i),materials.get(i),3,5);
            wild.setBaby(true);
            t.assertTrue(wild.isBaby() && DrakeCatalysts.reward(wild).isEmpty(),"juvenile "+i);
            var mount=FlightMounts.hatch(level,i,UUID.randomUUID());
            mount.setBaby(false);
            t.assertTrue(!mount.isBaby() && mount.ownerId()!=null && DrakeCatalysts.reward(mount).isEmpty(),"bonded "+i);
            check(t,ElementalDrakes.wild(i,true).create(level),ElementalDrakes.ELDERS.get(i),materials.get(i),8,12);
        }
        for (var kind:InfernalWilds.Kind.values())
            check(t,kind.type().create(level),kind.id,
                    kind==InfernalWilds.Kind.LAVA?materials.getFirst():Materials.UMBRAL_MARROW.get(),3,5);
        t.assertTrue(DrakeCatalysts.reward(BoneMarshal.WYRM.get().create(level)).isEmpty(),"marshal mount counted as wild");
        t.succeed();
    }

    @GameTest(template="site",batch=BATCH)
    public static void playerCreditLootRulesAndReplay(GameTestHelper t) {
        var level=t.getLevel();
        var at=t.absolutePos(new BlockPos(8,4,8));
        var rule=level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT);
        boolean old=rule.get();
        try (var pressure=new DelveBattlePressure(level); var hunter=new Visitor(level,"DrakeHunter")) {
            hunter.p.setPos(at.south(4).getBottomCenter());
            var hit=level.damageSources().playerAttack(hunter.p);
            for (String mode:List.of("normal","noLoot","cancelled","noCredit")) {
                rule.set(!mode.equals("noLoot"),level.getServer());
                var mob=RedcragDrake.TYPE.get().create(level);
                mob.setPos(at.getBottomCenter());
                t.assertTrue(level.addFreshEntity(mob),"wild drake fixture");
                try {
                    if (!mode.equals("noCredit")) t.assertTrue(mob.hurt(hit,8),"no player damage");
                    mob.setHealth(0);
                    var drops=new ArrayList<ItemEntity>();
                    // A real hit followed by an environmental finisher keeps credit. A forged source alone does not.
                    var event=new LivingDropsEvent(mob,mode.equals("noCredit")?hit:level.damageSources().generic(),
                            drops,mode.equals("noCredit"));
                    event.setCanceled(mode.equals("cancelled"));
                    ThreatLedger.died(event);
                    ThreatLedger.died(new LivingDropsEvent(mob,hit,drops,true));
                    int count=drops.stream().map(ItemEntity::getItem).filter(s->s.is(Materials.FLAME_GLAND.get()))
                            .mapToInt(s->s.getCount()).sum();
                    t.assertTrue(mode.equals("normal")?count>=3 && count<=5:count==0,"settlement "+mode+" "+count);
                } finally { mob.discard(); }
            }
            // Exercise the registered death event as well as the isolated drop-list checks above.
            var elder=ElementalDrakes.wild(1,true).create(level);
            elder.setPos(at.getBottomCenter());
            // Keep the heart on this floor instead of the top of the test enclosure.
            var floor=level.getBlockState(at.below());
            var area=new AABB(at).inflate(9);
            var prior=level.getEntitiesOfClass(ItemEntity.class,area);
            t.assertTrue(level.addFreshEntity(elder),"elder fixture");
            try {
                level.setBlock(at.below(),Blocks.STONE.defaultBlockState(),2);
                t.assertTrue(elder.hurt(hit,10000) && elder.isDeadOrDying(),"elder survived");
                var drops=level.getEntitiesOfClass(ItemEntity.class,area,e->!prior.contains(e));
                var frost=drops.stream().map(ItemEntity::getItem).filter(s->s.is(Materials.FROST_MARROW.get()))
                        .mapToInt(s->s.getCount()).sum();
                t.assertTrue(frost>=8 && frost<=12 && drops.stream().anyMatch(e->e.getItem().is(ElderTreasures.HEARTS.get(1).get())),
                        "elder material displaced heart or paid twice");
            } finally {
                elder.discard();
                level.setBlock(at.below(),floor,2);
                level.getEntitiesOfClass(ItemEntity.class,area,e->!prior.contains(e)).forEach(ItemEntity::discard);
            }
        } finally { rule.set(old,level.getServer()); }
        t.succeed();
    }
}
