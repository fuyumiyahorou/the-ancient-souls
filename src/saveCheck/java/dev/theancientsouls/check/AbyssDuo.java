package dev.theancientsouls.check;

import dev.theancientsouls.abyss.fragment.SoulFragment;
import dev.theancientsouls.abyss.gate.AbyssGates;
import dev.theancientsouls.expedition.WorldPressure;
import dev.theancientsouls.expedition.SoulSeals;
import dev.theancientsouls.bestiary.BestiaryLedger;
import dev.theancientsouls.bestiary.BestiarySync;
import dev.theancientsouls.remains.MemorialPage;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.Vec3;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Only timing and target IDs cross the file barrier. Both fragment hits use
 * client attack packets. The fixture never writes the ledger, rewards or advancements. */
final class AbyssDuo {
    private static final boolean OFFLINE=Boolean.getBoolean("tas.duoOffline");
    private static int graveId;
    private static BlockPos grave;
    private static String requested="";
    static final String[] HOST={"host-record","host-finish","host-paid","host-final"};
    static final String[] GUEST=OFFLINE
            ? new String[]{"guest-record","guest-hit","guest-leave","guest-rejoin","guest-slot","guest-pack-login"}
            : new String[]{"guest-record","guest-hit","guest-paid","guest-recover","guest-leave","guest-rejoin","guest-slot","guest-pack-login"};
    private enum Step { JOIN, FIND, SEALS, HOST, VISITOR, HERO, KILL, RECORDS, FRAGMENT, HIT, RESPAWN,
        LEAVE, FINISH, RETURN, REENTER, RECOVER, REJOIN, QUIT, FINAL }
    private static Step step=Step.JOIN;
    private static int ticks,kinds;
    private static double points;
    private static UUID visitor;
    private static AbyssFixture.City city;
    private static Mob fragment;
    private static float health;

    private static void signal(Path folder,String name,int value) throws IOException {
        var temp=folder.resolve(name+".part");
        Files.writeString(temp,Integer.toString(value));
        Files.move(temp,folder.resolve(name),StandardCopyOption.ATOMIC_MOVE);
    }
    private static boolean ack(Path folder,String name) { return Files.isRegularFile(folder.resolve(name+".ok")); }
    private static void next(Step value) {
        System.out.println("TAS_DUO_ABYSS step="+value+" afterTicks="+ticks);
        step=value;
        ticks=0;
    }

    private static boolean paid(Player p) {
        var prism=BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(MOD_ID,"soul_prism"));
        var chord=p.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolder(ResourceLocation.fromNamespaceAndPath(MOD_ID,"last_chord")).orElseThrow();
        int prisms=p.getInventory().countItem(prism);
        int books=p.getInventory().items.stream().filter(s->s.is(Items.ENCHANTED_BOOK)
                && EnchantmentHelper.getEnchantmentsForCrafting(s).getLevel(chord)==1).mapToInt(ItemStack::getCount).sum();
        expect(prisms<=2 && books<=1,"duplicate finale "+p.getName().getString()+" "+prisms+"/"+books);
        return prisms==2 && books==1;
    }

    private static void ready(ServerPlayer p) {
        expect(!paid(p) && p.getMainHandItem().isEmpty(),"unexpected starting inventory");
        p.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE,24000,4,false,false));
    }

    private static void face(ServerPlayer player) {
        var at=fragment.position().add(0,0,-4);
        player.teleportTo(at.x,at.y,at.z);
        player.setDeltaMovement(Vec3.ZERO);
        expect(AbyssGates.engaged(fragment,player),"outside fight "+player);
    }

    private static void records(ServerPlayer p,int fragments) {
        expect(BestiaryLedger.kills(p,AbyssFixture.HEROES[city.door.hero()])==1
                && BestiaryLedger.kills(p,"soul_fragment")==fragments,"wrong contribution ledger "+p);
    }

    private static void noSeals(ServerPlayer p) {
        for (var dim:java.util.List.of(Level.OVERWORLD,Level.NETHER,Level.END))
            expect(p.getInventory().countItem(SoulSeals.forDimension(dim))==0,"unexpected seal");
    }

    static boolean tick(ServerPlayer host,ServerPlayer guest,Path folder) throws IOException {
        var home=host.serverLevel().getServer().overworld();
        expect(++ticks<2200 && host.isAlive(),"abyss duo timeout or host death "+step);
        if (guest!=null && visitor!=null) expect(guest.getUUID().equals(visitor) && (step==Step.RESPAWN || guest.isAlive()),"changed visitor");
        switch (step) {
            case JOIN -> {
                if (guest==null) return false;
                visitor=guest.getUUID();
                home.getGameRules().getRule(GameRules.RULE_DO_IMMEDIATE_RESPAWN).set(true,home.getServer());
                home.getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(false,home.getServer());
                ready(host);
                ready(guest);
                points=WorldPressure.adventurePoints(home);
                kinds=WorldPressure.bossCount(home);
                next(Step.FIND);
            }
            case FIND -> {
                if (city==null) city=AbyssFixture.find(home,-1);
                if (city==null) return false;
                if (!AbyssFixture.insert(guest,city,0)) return false;
                next(Step.SEALS);
            }
            case SEALS -> {
                if (!AbyssFixture.insert(host,city,1,2)) return false;
                noSeals(guest);
                noSeals(host);
                AbyssFixture.enter(host,city);
                next(Step.HOST);
            }
            case HOST -> {
                if (!AbyssFixture.arrived(host,city)) return false;
                AbyssFixture.stand(guest,city);
                AbyssFixture.enter(guest,city);
                next(Step.VISITOR);
            }
            case VISITOR -> {
                if (!AbyssFixture.arrived(guest,city)) return false;
                AbyssFixture.approach(host,city);
                AbyssFixture.approach(guest,city);
                next(Step.HERO);
            }
            case HERO -> {
                var hero=AbyssFixture.boss(host,city);
                if (hero==null) return false;
                float before=hero.getHealth();
                expect(hero.hurt(guest.damageSources().playerAttack(guest),6) && hero.isAlive()
                        && hero.getHealth()<before,"visitor hit ignored");
                next(Step.KILL);
            }
            case KILL -> {
                if (ticks<21) return false;
                var hero=AbyssFixture.boss(host,city);
                expect(hero!=null && hero.hurt(host.damageSources().playerAttack(host),20000) && city.won()==1,"hero credit");
                AbyssFixture.approach(host,city);
                next(Step.RECORDS);
            }
            case RECORDS -> {
                if (ticks==1) {
                    records(host,0);
                    records(guest,0);
                    signal(folder,"host-record",city.door.hero());
                    signal(folder,"guest-record",city.door.hero());
                }
                if (!ack(folder,"host-record") || !ack(folder,"guest-record")) return false;
                next(Step.FRAGMENT);
            }
            case FRAGMENT -> {
                fragment=AbyssFixture.boss(host,city);
                if (fragment==null) return false;
                health=fragment.getHealth();
                face(guest);
                signal(folder,"guest-hit",fragment.getId());
                next(Step.HIT);
            }
            case HIT -> {
                if (!ack(folder,"guest-hit") || fragment.getHealth()>=health) return false;
                expect(fragment.isAlive() && city.won()==1 && !paid(guest),"early finale");
                System.out.println("TAS_DUO_ABYSS_HIT visitor="+visitor+" before="+health+" after="+fragment.getHealth());
                if (OFFLINE) {
                    signal(folder,"guest-leave",0);
                    next(Step.LEAVE);
                } else {
                    expect(guest.getInventory().getItem(8).isEmpty() && guest.getInventory().countItem(Items.DIAMOND)==0,"marker collision");
                    guest.getInventory().setItem(8,new ItemStack(Items.DIAMOND,7));
                    guest.kill();
                    expect(!guest.isAlive(),"visitor survived kill");
                    next(Step.RESPAWN);
                }
            }
            case RESPAWN -> {
                if (guest==null || !guest.isAlive() || guest.serverLevel()!=home || guest.tickCount<20) return false;
                ready(guest);
                noSeals(guest);
                var page=MemorialPage.read(guest,0);
                expect(page.total()==1 && guest.getInventory().countItem(Items.DIAMOND)==0,"missing death record");
                var row=page.entries().getFirst();
                expect(row.state()==MemorialPage.State.PENDING && row.items()>0 && row.position()!=null &&
                        row.dimension().equals(AbyssGates.ABYSS.location().toString()) && city.door.anchor().equals(row.entrance()),
                        "wrong city on death "+row);
                graveId=row.id();
                grave=row.position();
                System.out.println("TAS_DUO_ABYSS_DEATH home="+guest.level().dimension()+" pending="+row);
                next(Step.LEAVE);
            }
            case LEAVE -> {
                if (OFFLINE && (guest!=null || !ack(folder,"guest-leave"))) return false;
                if (fragment.invulnerableTime>0) return false;
                expect(fragment.isAlive() && !paid(host),"lost live encounter");
                face(host);
                // Isolate credit and delivery from DPS. The guest already damaged the full-health boss.
                fragment.setHealth(.01f);
                signal(folder,"host-finish",fragment.getId());
                next(Step.FINISH);
            }
            case FINISH -> {
                expect(OFFLINE ? guest==null : guest!=null && guest.serverLevel()==home,"visitor returned before credit");
                if (!ack(folder,"host-finish") || fragment.isAlive() || !paid(host)) return false;
                expect(city.won()==2,"missing victory");
                AbyssFixture.prizes(host);
                records(host,1);
                if (!OFFLINE) {
                    if (!paid(guest)) return false;
                    AbyssFixture.prizes(guest);
                    records(guest,0);
                    signal(folder,"guest-paid",city.door.hero());
                    next(Step.RETURN);
                } else {
                    signal(folder,"guest-rejoin",city.door.hero());
                    next(Step.REJOIN);
                }
                signal(folder,"host-paid",city.door.hero());
            }
            case RETURN -> {
                if (!ack(folder,"guest-paid") || !ack(folder,"host-paid")) return false;
                noSeals(guest);
                AbyssFixture.stand(guest,city);
                AbyssFixture.enter(guest,city);
                next(Step.REENTER);
            }
            case REENTER -> {
                if (!AbyssFixture.arrived(guest,city)) return false;
                noSeals(guest);
                AbyssFixture.position(guest,grave);
                signal(folder,"guest-recover",graveId);
                next(Step.RECOVER);
            }
            case RECOVER -> {
                if (!ack(folder,"guest-recover")) return false;
                if (guest!=null) {
                    if (MemorialPage.read(guest,0).total()!=0 || ack(folder,"guest-leave")) return false;
                    expect(guest.getInventory().countItem(Items.DIAMOND)==7,"grave recovered incorrectly");
                    AbyssFixture.prizes(guest);
                    if (!Files.exists(folder.resolve("guest-leave"))) signal(folder,"guest-leave",0);
                    return false;
                }
                if (!ack(folder,"guest-leave")) return false;
                signal(folder,"guest-rejoin",city.door.hero());
                next(Step.REJOIN);
            }
            case REJOIN -> {
                if (guest==null || !ack(folder,"guest-rejoin") || !ack(folder,"host-paid")) return false;
                AbyssFixture.prizes(guest);
                signal(folder,"guest-slot",0);
                next(Step.QUIT);
            }
            case QUIT -> {
                if (guest!=null || !ack(folder,"guest-slot")) return false;
                signal(folder,"guest-pack-login",city.door.hero());
                signal(folder,"host-final",city.door.hero());
                next(Step.FINAL);
            }
            case FINAL -> {
                if (guest==null || guest.tickCount<100 || !ack(folder,"guest-pack-login") || !ack(folder,"host-final")) return false;
                AbyssFixture.prizes(host);
                AbyssFixture.prizes(guest);
                expect(city.won()==2 && WorldPressure.adventurePoints(home)==points && WorldPressure.bossCount(home)==kinds,
                        "abyss changed progression");
                records(host,1);
                records(guest,0);
                if (!OFFLINE) expect(MemorialPage.read(guest,0).total()==0 && guest.getInventory().countItem(Items.DIAMOND)==7,
                        "grave contents changed after rejoin");
                System.out.println("TAS_DUO_ABYSS_OK winner=host heroBoth=1 fragmentHost=1 fragmentVisitor=0 offline="+OFFLINE+
                        " deathReturn="+!OFFLINE+" visitor="+visitor+" reconnects=2 eachPrisms=2 eachBooks=1");
                return true;
            }
        }
        return false;
    }

    static boolean input(Minecraft mc,String name,Path folder) throws IOException {
        if (mc.screen!=null) return false;
        var p=mc.player;
        if (name.equals("guest-hit") || name.equals("host-finish")) {
            int id=Integer.parseInt(Files.readString(folder.resolve(name)));
            if (mc.level.dimension()!=AbyssGates.ABYSS || !(mc.level.getEntity(id) instanceof SoulFragment target)
                    || !target.isAlive() || target.getBoundingBox().distanceToSqr(p.getEyePosition())>9
                    || p.getAttackStrengthScale(.5f)<.99f) return false;
            mc.gameMode.attack(p,target);
            return true;
        }
        if (name.equals("guest-recover")) {
            if (mc.level.dimension()!=AbyssGates.ABYSS || p.tickCount<15) return false;
            mc.getConnection().sendCommand("remains gather "+Files.readString(folder.resolve(name))+" 0");
            return true;
        }
        if (name.equals("guest-leave")) return OFFLINE ? !paid(p) : paid(p) && p.getInventory().countItem(Items.DIAMOND)==7;
        if (name.equals("guest-slot")) return paid(p);
        if (name.equals("guest-pack-login") && p.tickCount<100) return false;
        if (name.equals("guest-paid") && mc.level.dimension()!=Level.OVERWORLD) return false;
        if (!name.endsWith("-record") && !paid(p)) return false;
        if (!name.equals(requested)) {
            BestiarySync.request();
            requested=name;
            return false;
        }
        if (!BestiarySync.ready()) return false;
        String id=AbyssFixture.HEROES[Integer.parseInt(Files.readString(folder.resolve(name)))];
        int fragments=name.startsWith("host-") && !name.endsWith("-record") ? 1 : 0;
        expect(BestiarySync.kills(id)==1 && BestiarySync.kills("soul_fragment")==fragments,"client bestiary mismatch "+name);
        System.out.println("TAS_DUO_RECORDS "+name+" "+id+"=1 fragments="+fragments);
        return true;
    }
}
