package dev.theancientsouls.expedition;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.affinity.Affinity;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.GearPolicy;
import dev.theancientsouls.golden.tribe.PiglinTribes;
import dev.theancientsouls.illager.army.IllagerArmy;
import dev.theancientsouls.illager.king.WarKing;
import dev.theancientsouls.illager.rewards.IllagerRewards;
import dev.theancientsouls.ecology.Elites;
import dev.theancientsouls.travel.Travel;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class HuntCreditTests {
    private record Ledger(ServerLevel level, PressureData previous) implements AutoCloseable {
        Ledger(ServerLevel level) {
            this(level,WorldPressure.data(level));
            replace(new PressureData());
        }
        void replace(PressureData progress) {
            level.getServer().overworld().getDataStorage().set(WorldPressure.KEY,progress);
            WorldPressure.refresh(level);
        }
        CompoundTag entries(String group) {
            return WorldPressure.data(level).save(new CompoundTag(),level.registryAccess()).getCompound(group);
        }
        @Override public void close() { replace(previous); }
    }

    public static final class Visitor extends dev.theancientsouls.expedition.Visitor {
        public Visitor(ServerLevel level, String name) { super(level, name); }
    }

    private static Mob target(GameTestHelper t) {
        var mob=EntityType.HUSK.create(t.getLevel());
        mob.getPersistentData().putBoolean(Elites.ELITE,true);
        mob.getPersistentData().putString(MOD_ID+":elite_kind","WEBBER");
        mob.setPos(t.absolutePos(new BlockPos(2,1,2)).getBottomCenter());
        t.assertTrue(t.getLevel().addFreshEntity(mob),"cannot deploy target");
        return mob;
    }

    @GameTest(template="empty",batch="hunt_credit")
    public static void immuneEnvironmentPetAndTwoHunters(GameTestHelper t) {
        var level=t.getLevel();
        try (var ledger=new Ledger(level);var first=new Visitor(level,"HuntA");var second=new Visitor(level,"HuntB")) {
            var a=first.p;
            var b=second.p;
            a.setPos(t.absolutePos(new BlockPos(2,1,1)).getBottomCenter());
            b.setPos(a.position().add(1,0,0));
            var attack=level.damageSources().playerAttack(a);
            var wolf=EntityType.WOLF.create(level);
            wolf.tame(a);
            var pet=level.damageSources().mobAttack(wolf);
            var mob=target(t);
            mob.setInvulnerable(true);
            t.assertTrue(!mob.hurt(attack,5),"immune hit succeeded");
            mob.setInvulnerable(false);
            mob.hurt(pet,10000);
            mob.discard();
            t.assertTrue(ledger.entries("elite").isEmpty(),"pet-only kill or immune damage counted");
            mob=target(t);
            mob.setHealth(0);
            mob.die(attack);
            mob.discard();
            t.assertTrue(ledger.entries("elite").isEmpty(),"forged death source without damage counted");
            mob=target(t);
            t.assertTrue(mob.hurt(attack,2),"first hit");
            mob.invulnerableTime=0;
            t.assertTrue(mob.hurt(level.damageSources().playerAttack(b),2),"second hit");
            var saved=mob.saveWithoutId(new CompoundTag());
            mob.discard();
            mob=EntityType.HUSK.create(level);
            mob.load(saved);
            t.assertTrue(level.addFreshEntity(mob),"reload");
            mob.invulnerableTime=0;
            mob.hurt(pet,10000);
            t.assertTrue(mob.isDeadOrDying() && ledger.entries("elite").getInt("webber")==1,"pet finisher lost");
            ThreatLedger.died(new LivingDropsEvent(mob,pet,new ArrayList<>(),true));
            t.assertTrue(a.getInventory().countItem(Items.COPPER_INGOT)==0
                    && b.getInventory().countItem(Items.COPPER_INGOT)==2,"multiple or wrong recipients");
            mob.discard();
            mob=target(t);
            mob.hurt(attack,2);
            mob.invulnerableTime=0;
            mob.hurt(level.damageSources().fall(),10000);
            t.assertTrue(a.getInventory().countItem(Items.COPPER_INGOT)==1
                    && ledger.entries("elite").size()==1,"trap finisher or repeated world first");
            mob.discard();
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="hunt_credit")
    public static void quietHuntRequiresPresenceAndNoReset(GameTestHelper t) {
        var level=t.getLevel();
        try (var ledger=new Ledger(level);var first=new Visitor(level,"HuntTime")) {
            var p=first.p;
            var here=t.absolutePos(new BlockPos(2,1,1)).getBottomCenter();
            p.setPos(here);
            var mob=target(t);
            var attack=level.damageSources().playerAttack(p);
            mob.hurt(attack,3);
            long now=level.getServer().overworld().getGameTime();
            t.assertTrue(HuntParticipation.active(level,mob,now+2000)!=null,"continuing battle expired");
            mob.setHealth(mob.getMaxHealth());
            t.assertTrue(HuntParticipation.active(level,mob,now+2000)==null,"full reset retained tags");
            mob.invulnerableTime=0;
            mob.hurt(attack,3);
            p.setPos(here.add(0,0,220));
            t.assertTrue(HuntParticipation.active(level,mob,now+2000)==null,"departed player retained tag");
            p.setPos(here);
            mob.invulnerableTime=0;
            mob.hurt(level.damageSources().fall(),10000);
            t.assertTrue(ledger.entries("elite").isEmpty(),"old hunt revived on return");
            mob.discard();
        }
        t.succeed();
    }

    private static final BlockPos SITE=new BlockPos(8,224,8);
    private static void load(GameTestHelper t,ServerLevel level) {
        var pos=new ChunkPos(SITE);
        level.getChunkSource().addRegionTicket(TicketType.POST_TELEPORT,pos,0,-1);
        level.getChunkAt(SITE);
        t.assertTrue(level.areEntitiesLoaded(pos.toLong()),"waiting for entity index in "+level.dimension());
    }

    @GameTest(template="empty",batch="hunt_origins",timeoutTicks=350)
    public static void originLockedAndLegacyWither(GameTestHelper t) {
        var home=t.getLevel();
        var server=home.getServer();
        var levels=List.of(home,server.getLevel(Level.NETHER),server.getLevel(Level.END));
        t.startSequence().thenWaitUntil(()->{
            for (var level:levels) load(t,level);
        }).thenExecute(()-> {
            var abyss=ResourceKey.create(Registries.DIMENSION,ResourceLocation.fromNamespaceAndPath(MOD_ID,"abyss"));
            t.assertTrue(!BossIdentities.mainWorld(abyss),"abyss can affect world pressure");
            try (var ledger=new Ledger(home);var hunter=new Visitor(home,"HuntWither")) {
                var legacy=new CompoundTag();
                var entries=new CompoundTag();
                entries.putInt("wither",3);
                legacy.put("boss",entries);
                ledger.replace(PressureData.load(legacy,home.registryAccess()));
                var ids=List.of("wither","wither_nether","wither_end");
                for (int i=0;i<levels.size();i++) {
                    var level=levels.get(i);
                    hunter.move(level,SITE.south(2));
                    var mob=EntityType.WITHER.create(level);
                    mob.setPos(SITE.getBottomCenter());
                    t.assertTrue(level.addFreshEntity(mob),"wither join");
                    var kind=BossIdentities.of(mob);
                    t.assertTrue(kind.id().equals(ids.get(i)) && !kind.apex() && kind.dimension()==level.dimension()
                            && mob.hasCustomName(),"wrong origin "+kind);
                    if (i==2) t.assertTrue(Affinity.of(mob).equals(Set.of(Affinity.CURSE,Affinity.ENDER)),"void affinity");
                    mob.setCustomName(Component.literal("Keeper"));
                    var nbt=mob.saveWithoutId(new CompoundTag());
                    mob.discard();
                    var moved=EntityType.WITHER.create(home);
                    moved.load(nbt);
                    t.assertTrue(home.addFreshEntity(moved),"wither rejoin");
                    t.assertTrue(kind.equals(BossIdentities.of(moved)) && moved.getName().getString().equals("Keeper"),
                            "origin or name lost on transfer");
                    hunter.move(home,SITE.south(2));
                    moved.hurt(home.damageSources().playerAttack(hunter.p),10000);
                    t.assertTrue(moved.isDeadOrDying() && ledger.entries("boss").size()==i+1
                            && ledger.entries("boss").getInt(ids.get(i))==(i==0 ? 3 : 4),"wither duplicate or wrong weight "+i);
                    moved.discard();
                }
            }
        }).thenSucceed();
    }

    @GameTest(template="empty",batch="hunt_chiefs",timeoutTicks=350)
    public static void fiveChiefsRepeatAndLoot(GameTestHelper t) {
        var home=t.getLevel();
        var level=home.getServer().getLevel(Level.NETHER);
        var site=SITE.above(11);
        var region=new AABB(site).inflate(3);
        t.startSequence().thenWaitUntil(()->load(t,level)).thenExecute(()->{
            var ids=List.of("redgold","bloodfang","ash","blackrock","furnace");
            t.assertTrue(level.getEntitiesOfClass(ItemEntity.class,region).isEmpty(),"unclean chief site");
            try (var ledger=new Ledger(home);var hunter=new Visitor(home,"ChiefHunt")) {
                hunter.move(level,site.south(2));
                for (int i=0;i<5;i++) for (int fight=0;fight<3;fight++) {
                    var mob=PiglinTribes.create(level,i);
                    mob.setPos(site.getBottomCenter());
                    var kit=mob.getMainHandItem().copy();
                    t.assertTrue(level.addFreshEntity(mob),"cannot spawn "+ids.get(i));
                    var kind=BossIdentities.of(mob);
                    t.assertTrue(kind!=null && !kind.apex() && kind.id().equals(ids.get(i)+"_chief")
                            && kind.weight()==(i<3?3:4) && Affinity.GOLD.matches(mob),"wrong kind "+kind);
                    t.assertTrue(Equipment.isEquipment(kit)
                            && net.minecraft.world.item.ItemStack.isSameItemSameComponents(kit,mob.getMainHandItem())
                            && Equipment.isEquipment(mob.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST))
                            && !GearPolicy.disabled(mob.getMainHandItem()),"incorrect loadout "+ids.get(i)+" "+kit);
                    if (fight>0) mob.hurt(level.damageSources().playerAttack(hunter.p),20);
                    mob.invulnerableTime=0;
                    mob.hurt(level.damageSources().fall(),10000);
                    var drops=level.getEntitiesOfClass(ItemEntity.class,region);
                    String crest=ids.get(i)+"_crest";
                    t.assertTrue(mob.isDeadOrDying() && ledger.entries("boss").size()==i+(fight==0?0:1)
                            && drops.stream().noneMatch(e->e.getItem().is(SoulSeals.forDimension(Level.NETHER)))
                            && drops.stream().filter(e->net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(
                                    e.getItem().getItem()).getPath().equals(crest)).count()==(fight==0?0:1)
                            && drops.stream().filter(e->e.getItem().is(kit.getItem())).count()==(fight==0?0:1),
                            "wrong chief drops "+ids.get(i)+" fight "+fight+" "+drops);
                    drops.forEach(ItemEntity::discard);
                    mob.discard();
                }
            }
        }).thenSucceed();
    }

    @GameTest(template="empty",batch="war_rewards")
    public static void warKingAndOfficers(GameTestHelper t) {
        var level=t.getLevel();
        var site=t.absolutePos(new BlockPos(2,1,3));
        var region=new AABB(site).inflate(8);
        var rule=level.getGameRules().getRule(GameRules.RULE_DOMOBLOOT);
        boolean previous=rule.get();
        var old=Set.copyOf(level.getEntitiesOfClass(ItemEntity.class,region));
        try (var ledger=new Ledger(level);var hunter=new Visitor(level,"WarLoot")) {
            var p=hunter.p;
            p.setPos(site.north(2).getBottomCenter());
            for (int i=0;i<4;i++) {
                rule.set(i!=1,level.getServer());
                var king=WarKing.create(level);
                king.setPos(site.getBottomCenter());
                t.assertTrue(level.addFreshEntity(king),"war king spawn");
                if (i>0) king.hurt(level.damageSources().playerAttack(p),20);
                king.invulnerableTime=0;
                king.hurt(level.damageSources().fall(),10000);
                t.assertTrue(king.isDeadOrDying(),"king survived");
                ThreatLedger.died(new LivingDropsEvent(king,level.damageSources().fall(),new ArrayList<>(),false));
                var drops=level.getEntitiesOfClass(ItemEntity.class,region,e->!old.contains(e));
                int ingots=drops.stream().filter(e->e.getItem().is(IllagerRewards.INGOT.get()))
                        .mapToInt(e->e.getItem().getCount()).sum();
                int seals=drops.stream().filter(e->e.getItem().is(SoulSeals.forDimension(Level.OVERWORLD)))
                        .mapToInt(e->e.getItem().getCount()).sum();
                t.assertTrue(ledger.entries("boss").getInt(WarKing.ID)==(i==0?0:5)
                        && (i>=2 ? ingots>=7 && ingots<=9 && seals==1 : ingots==0 && seals==0)
                        && drops.stream().noneMatch(e->Equipment.isEquipment(e.getItem())),
                        "king duplicate or wrong award fight="+i+" ingots="+ingots+" seals="+seals);
                king.discard();
                drops.forEach(ItemEntity::discard);
            }
            for (var unit:IllagerArmy.Unit.values()) if (unit.officer()) {
                var officer=IllagerArmy.create(level,site,unit);
                t.assertTrue(level.addFreshEntity(officer),"officer spawn "+unit);
                officer.hurt(level.damageSources().playerAttack(p),10000);
                var drops=level.getEntitiesOfClass(ItemEntity.class,region,e->!old.contains(e));
                t.assertTrue(ledger.entries("boss").contains(unit.encounterId())
                        && drops.stream().filter(e->Equipment.isHead(e.getItem())
                                && dev.theancientsouls.equipment.PartGrades.key(e.getItem()).equals("steel")).count()==1
                        && drops.stream().noneMatch(e->e.getItem().is(SoulSeals.forDimension(Level.OVERWORLD))),
                        "officer payout "+unit+" "+drops);
                officer.discard();
                drops.forEach(ItemEntity::discard);
            }
        } finally {
            rule.set(previous,level.getServer());
        }
        t.succeed();
    }

    @GameTest(template="empty",batch="war_rewards")
    public static void oldRaidIdentitiesRemainSpent(GameTestHelper t) {
        var level=t.getLevel();
        var site=t.absolutePos(new BlockPos(2,1,2));
        var old=new CompoundTag();
        var entries=new CompoundTag();
        entries.putInt("raid_captain",1);
        entries.putInt("raid_ravager",2);
        entries.putInt("raid_evoker",2);
        old.put("boss",entries);
        var data=PressureData.load(old,level.registryAccess());
        for (var unit:List.of(IllagerArmy.Unit.CAPTAIN,IllagerArmy.Unit.RAVAGER,
                IllagerArmy.Unit.RIDER,IllagerArmy.Unit.EVOKER)) {
            var mob=IllagerArmy.create(level,site,unit);
            if (!unit.officer()) t.assertTrue(ThreatLedger.classify(mob)==null,"outside siege "+unit);
            mob.addTag(MOD_ID+":siege");
            mob.getPersistentData().putUUID(MOD_ID+":siege",UUID.randomUUID());
            var threat=ThreatLedger.classify(mob);
            String expected=switch (unit) {
                case CAPTAIN -> "raid_captain";
                case EVOKER -> "raid_evoker";
                default -> "raid_ravager";
            };
            t.assertTrue(threat!=null && expected.equals(threat.id()) && threat.tier()==entries.getInt(expected)
                    && !data.record(threat.category(),threat.id(),threat.tier()) && data.bossCount()==3,
                    "duplicate raid progression "+unit+" "+threat);
        }
        t.succeed();
    }

    private static final class Dragon extends EnderDragon {
        Dragon(ServerLevel end) {
            super(EntityType.ENDER_DRAGON,end);
            setPos(SITE.offset(0,10,2).getBottomCenter());
            setSilent(true);
        }
        void step() { tickDeath(); }
    }

    private static List<ItemEntity> seals(ServerLevel level) {
        return level.getEntitiesOfClass(ItemEntity.class,new AABB(SITE).inflate(16),
                item->item.getItem().is(SoulSeals.forDimension(Level.END)));
    }

    @GameTest(template="empty",batch="hunt_dragon",timeoutTicks=500)
    public static void dragonFlightReloadAndRenewableSeal(GameTestHelper t) {
        var home=t.getLevel();
        var end=home.getServer().getLevel(Level.END);
        t.startSequence().thenWaitUntil(()->load(t,end)).thenExecute(()->{
            var rule=end.getGameRules().getRule(GameRules.RULE_DOMOBLOOT);
            boolean previous=rule.get();
            var pad=SITE.below();
            var old=end.getBlockState(pad);
            t.assertTrue(old.isAir() && seals(end).isEmpty(),"occupied test site");
            end.setBlock(pad,Blocks.END_STONE.defaultBlockState(),2);
            try (var ledger=new Ledger(home);var first=new Visitor(home,"HuntDragonA");var second=new Visitor(home,"HuntDragonB")) {
                first.move(end,SITE);
                second.move(end,SITE);
                for (int fight=0;fight<3;fight++) {
                    rule.set(fight>0,end.getServer());
                    var dragon=new Dragon(end);
                    dragon.getPhaseManager().setPhase(EnderDragonPhase.HOLDING_PATTERN);
                    t.assertTrue(end.addFreshEntity(dragon),"dragon join");
                    dragon.hurt(end.damageSources().playerAttack(first.p),20);
                    dragon.invulnerableTime=0;
                    dragon.hurt(end.damageSources().playerAttack(second.p),10000);
                    t.assertTrue(dragon.getPhaseManager().getCurrentPhase().getPhase()==EnderDragonPhase.DYING
                            && dragon.getHealth()==1,"not in dying flight");
                    dragon.getPhaseManager().getCurrentPhase().doServerTick();
                    t.assertTrue(dragon.isDeadOrDying(),"did not reach final animation");
                    for (int tick=0;tick<70;tick++) dragon.step();
                    var saved=dragon.saveWithoutId(new CompoundTag());
                    dragon.discard();
                    dragon=new Dragon(end);
                    dragon.load(saved);
                    t.assertTrue(end.addFreshEntity(dragon) && dragon.dragonDeathTime==70,"death animation reload");
                    for (int tick=70;tick<199;tick++) dragon.step();
                    t.assertTrue(seals(end).isEmpty() && (fight!=0 || !ledger.entries("boss").contains("ender_dragon")),
                            "paid out before death animation finished");
                    dragon.step();
                    t.assertTrue(dragon.isRemoved() && ledger.entries("boss").getInt("ender_dragon")==5
                            && ledger.entries("boss").size()==1,"missing or repeated dragon credit");
                    var drops=seals(end);
                    t.assertTrue(drops.size()==(fight==0 ? 0 : 1),"seal count "+fight+" "+drops);
                    if (!drops.isEmpty()) {
                        var item=drops.getFirst();
                        t.assertTrue(item.getItem().getCount()==1 && Travel.clear(end,item.blockPosition())
                                && item.isNoGravity() && item.isInvulnerable(),"unsafe or multiplied seal");
                        item.discard();
                    }
                }
            } finally {
                rule.set(previous,end.getServer());
                end.setBlock(pad,old,2);
                for (var entity:end.getEntities(null,new AABB(SITE).inflate(18,45,18)))
                    if (entity instanceof Dragon || entity instanceof ItemEntity
                            || entity instanceof net.minecraft.world.entity.ExperienceOrb
                            || entity instanceof dev.theancientsouls.souls.SoulOrb) entity.discard();
            }
        }).thenSucceed();
    }
}
