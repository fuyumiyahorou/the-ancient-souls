package dev.theancientsouls.enchant;

import com.mojang.authlib.GameProfile;
import dev.theancientsouls.ecology.RedcragDrake;
import dev.theancientsouls.equipment.Equipment;
import dev.theancientsouls.equipment.Fittings;
import dev.theancientsouls.realms.RealmRunes;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.entity.projectile.ThrownTrident;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class SlayerTests {
    private static final List<String> FAMILIES=List.of("illager","curse","myth","nature","ender","gold","aquatic");
    private static Holder<Enchantment> key(GameTestHelper t,String family,int tier) {
        String name=family.equals("sharpness") ? family : family+"_slayer";
        String id=switch (tier) {
            case 1 -> MOD_ID+":advanced_"+name;
            case 2 -> MOD_ID+":pinnacle_"+name;
            default -> switch (family) {
                case "nature" -> "minecraft:bane_of_arthropods";
                case "curse" -> "minecraft:smite";
                case "sharpness","impaling","density","breach" -> "minecraft:"+family;
                default -> MOD_ID+":"+name;
            };
        };
        return t.getLevel().registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                .getHolder(ResourceLocation.parse(id)).orElseThrow();
    }

    @GameTest(template="empty",batch="slayers")
    public static void matrixAndAssembly(GameTestHelper t) {
        var all=new ArrayList<Holder<Enchantment>>();
        var marks=new HashSet<Integer>();
        for (var family:FAMILIES) for (int tier=0;tier<3;tier++) {
            var rune=key(t,family,tier);
            all.add(rune);
            t.assertTrue(marks.add(RuneMark.forId(rune.getRegisteredName()))
                    && RuneTiers.family(rune).equals(key(t,family,0).getRegisteredName())
                    && RuneTiers.tier(rune).equals(List.of("standard","advanced","pinnacle").get(tier))
                    && Enchanting.cap(rune)==10,"slayer grade or family "+rune);
            for (int i=0;i<3;i++) {
                var sharp=key(t,"sharpness",i);
                t.assertTrue(Enchantment.areCompatible(rune,sharp) && RuneTiers.compatible(rune,sharp),
                        "slayer prevented sharpness "+rune+" "+sharp);
            }
            for (var other:List.of("impaling","density","breach"))
                t.assertTrue(!Enchantment.areCompatible(rune,key(t,other,0)),"lost "+other+" exclusion");
            for (var kind:List.of("sword","axe","spear","dagger","mace","trident","bow","crossbow","dark_gold_bow")) {
                var core=switch(kind) {
                    case "sword","axe","spear","dagger" -> Equipment.parts(Equipment.create(kind,"diamond")).getFirst();
                    default -> Fittings.core(kind);
                };
                t.assertTrue(Enchanting.put(core,rune,1)==1,"unsupported "+kind+" "+rune);
            }
            t.assertTrue(!Enchanting.supported(Fittings.core("iron_helmet"),rune),"slayer on armour");
        }
        for (var a:all) for (var b:all) if (!a.equals(b)) {
            t.assertTrue(!Enchantment.areCompatible(a,b) && !RuneTiers.compatible(a,b),"slayer conflict "+a+" "+b);
        }
        var parts=Equipment.parts(Equipment.create("sword","diamond"));
        parts.getFirst().enchant(key(t,"nature",2),1);
        parts.get(1).enchant(key(t,"curse",0),1);
        var issue=Enchanting.conflict(parts);
        t.assertTrue(issue!=null && issue.first()==0 && issue.second()==1,"different sockets bypassed slayer limit");
        var same=Equipment.parts(Equipment.create("sword","diamond"));
        same.getFirst().enchant(key(t,"curse",0),1);
        same.get(1).enchant(key(t,"sharpness",0),1);
        t.assertTrue(Enchanting.conflict(same)==null,"legacy smite blocked sharpness");
        t.succeed();
    }

    @GameTest(template="empty",batch="slayers")
    public static void exactDamageAndOriginalSlow(GameTestHelper t) {
        var level=t.getLevel();
        var targets=List.of(EntityType.PILLAGER.create(level),EntityType.ZOMBIE.create(level),
                RedcragDrake.TYPE.get().create(level),EntityType.CREEPER.create(level),EntityType.ENDERMAN.create(level),
                EntityType.PIGLIN.create(level),EntityType.COD.create(level));
        var user=EntityType.FOX.create(level);
        var source=level.damageSources().mobAttack(user);
        for (int i=0;i<7;i++) for (int tier=0;tier<3;tier++) {
            var blade=Equipment.parts(Equipment.create("sword","iron")).getFirst();
            blade.enchant(key(t,FAMILIES.get(i),tier),2);
            var weapon=Equipment.assemble(blade,new ItemStack(Items.STICK),new ItemStack(Items.STRING));
            var target=targets.get(i);
            t.assertTrue(Slayers.bonus(weapon,target)==5+tier*1.25f
                    && Slayers.bonus(weapon,targets.get((i+1)%7))==0,"target or grade "+i+" "+tier);
            t.assertTrue(EnchantmentHelper.modifyDamage(level,weapon,target,source,4)==4,"duplicate vanilla damage");
        }
        var blade=Equipment.parts(Equipment.create("sword","iron")).getFirst();
        blade.enchant(key(t,"nature",0),1);
        var bane=Equipment.assemble(blade,new ItemStack(Items.STICK),new ItemStack(Items.STRING));
        user.setItemSlot(EquipmentSlot.MAINHAND,bane);
        var spider=EntityType.SPIDER.create(level);
        var creeper=targets.get(3);
        for (var target:List.of(spider,creeper)) {
            t.assertTrue(target.hurt(source,4) && Math.abs(target.getMaxHealth()-target.getHealth()-6.5f)<0.001f,
                    "wrong actual mob damage");
            EnchantmentHelper.doPostAttackEffectsWithItemSource(level,target,source,bane);
            t.assertTrue(target.hasEffect(MobEffects.MOVEMENT_SLOWDOWN)==(target==spider),"wrong Bane slow target");
        }
        bane.enchant(key(t,"curse",2),1);
        t.assertTrue(Slayers.bonus(bane,creeper)==0,"malformed stack got a bonus");
        t.succeed();
    }

    @GameTest(template="empty",batch="slayers")
    public static void projectileSnapshot(GameTestHelper t) {
        var level=t.getLevel();
        var shooter=EntityType.FOX.create(level);
        shooter.setPos(t.absolutePos(new BlockPos(2,1,3)).getBottomCenter());
        for (var kind:List.of("bow","crossbow","trident","rocket")) {
            var core=Fittings.core(kind.equals("rocket") ? "crossbow" : kind);
            t.assertTrue(Enchanting.put(core,key(t,"nature",2),1)==1,"projectile rune");
            var weapon=Equipment.assemble(core,new ItemStack(Items.STICK),new ItemStack(Items.STRING));
            t.assertTrue(!weapon.isEmpty(),"projectile assembly "+kind);
            shooter.setItemSlot(EquipmentSlot.MAINHAND,weapon);
            var sources=level.damageSources();
            var source=switch (kind) {
                case "trident" -> sources.trident(new ThrownTrident(level,shooter,weapon),shooter);
                case "rocket" -> {
                    weapon.set(DataComponents.CHARGED_PROJECTILES,ChargedProjectiles.of(new ItemStack(Items.FIREWORK_ROCKET)));
                    ((CrossbowItem)weapon.getItem()).performShooting(level,shooter,InteractionHand.MAIN_HAND,weapon,1.6f,0,null);
                    var rockets=level.getEntitiesOfClass(FireworkRocketEntity.class,shooter.getBoundingBox().inflate(2),
                            r->r.getOwner()==shooter);
                    t.assertTrue(rockets.size()==1,"crossbow failed to launch a rocket");
                    yield sources.fireworks(rockets.getFirst(),shooter);
                }
                default -> sources.arrow(new Arrow(level,shooter,new ItemStack(Items.ARROW),weapon),shooter);
            };
            shooter.setItemSlot(EquipmentSlot.MAINHAND,ItemStack.EMPTY);
            var victim=EntityType.COW.create(level);
            float before=victim.getHealth();
            t.assertTrue(victim.hurt(source,3) && before-victim.getHealth()==6.75f,
                    "missing launch weapon or switched hand "+kind+" damage="+(before-victim.getHealth()));
            source.getDirectEntity().discard();
        }
        t.succeed();
    }

    private static void penalty(GameTestHelper t, FakePlayer p, ItemStack weapon,
                                net.minecraft.world.entity.LivingEntity target, float extra, String label) {
        var level=t.getLevel();
        p.setItemSlot(EquipmentSlot.MAINHAND,weapon);
        var source=level.damageSources().playerAttack(p);
        float base=EnchantmentHelper.modifyDamage(level,weapon,target,source,4);
        float smash=weapon.getItem().getAttackDamageBonus(target,base,source);
        t.assertTrue(weapon.getItem() instanceof MaceItem ? smash>20 : base>4,label+" missing fall/sharpness");
        for (int rank:new int[]{1,32}) {
            for (var skill:Equipment.skills(weapon)) dev.theancientsouls.core.PlayerState.setSkill(p,skill,rank);
            int gap=Equipment.deficit(p,weapon);
            t.assertTrue((gap>0)==(rank==1),label+" wrong deficit "+gap);
            var hit=new net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent(target,
                    new net.neoforged.neoforge.common.damagesource.DamageContainer(source,base+smash));
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(hit);
            float expected=(base+smash+(gap==0?extra:0))*dev.theancientsouls.souls.SkillEffects.damage(gap)/100f;
            t.assertTrue(!hit.isCanceled() && Math.abs(hit.getAmount()-expected)<.0001f,
                    label+" expected "+expected+" got "+hit.getAmount());
        }
    }

    @GameTest(template="empty",batch="slayers")
    public static void completeMeleePenalty(GameTestHelper t) {
        var level=t.getLevel();
        var targets=List.of(EntityType.PILLAGER.create(level),EntityType.ZOMBIE.create(level),
                RedcragDrake.TYPE.get().create(level),EntityType.CREEPER.create(level),EntityType.ENDERMAN.create(level),
                EntityType.PIGLIN.create(level),EntityType.COD.create(level));
        var p=player(t);
        for (int i=0;i<7;i++) for (int tier=0;tier<3;tier++) {
            var blade=Equipment.parts(Equipment.create("sword","diamond")).getFirst();
            blade.enchant(key(t,FAMILIES.get(i),tier),2);
            blade.enchant(key(t,"sharpness",tier),1);
            var sword=Equipment.assemble(blade,new ItemStack(Items.STICK),new ItemStack(Items.STRING));
            penalty(t,p,sword,targets.get(i),5+tier*1.25f,FAMILIES.get(i)+" tier "+tier);
        }
        p.fallDistance=10;
        var mace=Equipment.assemble(Fittings.core("mace"),new ItemStack(Items.STICK),new ItemStack(Items.STRING));
        penalty(t,p,mace,targets.getFirst(),0,"mace smash");
        float trained=smash(t,32,10);
        float ground=smash(t,32,0);
        float novice=smash(t,1,10);
        dev.theancientsouls.core.PlayerState.setSkill(p,"attack",1);
        float expected=trained*dev.theancientsouls.souls.SkillEffects.damage(Equipment.deficit(p,mace))/100f;
        t.assertTrue(trained>ground+20 && Math.abs(novice-expected)<.001f,
                "player.attack mace: ground="+ground+" fall="+trained+" novice="+novice+" expected="+expected);
        t.succeed();
    }

    private static float smash(GameTestHelper t,int rank,float fall) {
        var p=new FakePlayer(t.getLevel(),new GameProfile(UUID.randomUUID(),"Falling")) {
            void ready() { tickCount=40; attackStrengthTicker=60; }
        };
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(t.absolutePos(new BlockPos(2,1,1)).getBottomCenter());
        var weapon=Equipment.assemble(Fittings.core("mace"),new ItemStack(Items.STICK),new ItemStack(Items.STRING));
        p.setItemSlot(EquipmentSlot.MAINHAND,weapon);
        weapon.forEachModifier(EquipmentSlot.MAINHAND,(key,mod)->p.getAttribute(key).addOrUpdateTransientModifier(mod));
        dev.theancientsouls.core.PlayerState.setSkill(p,"attack",rank);
        p.ready();
        p.setOnGround(fall==0);
        p.fallDistance=fall;
        var cow=EntityType.COW.create(t.getLevel());
        cow.setPos(p.position().add(0,0,2));
        cow.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(200);
        cow.setHealth(200);
        p.attack(cow);
        return 200-cow.getHealth();
    }

    private static FakePlayer player(GameTestHelper t) {
        var p=new FakePlayer(t.getLevel(),new GameProfile(UUID.randomUUID(),"Slayer"));
        p.setGameMode(GameType.SURVIVAL);
        p.setPos(t.absolutePos(new BlockPos(2,1,3)).getBottomCenter());
        return p;
    }

    @GameTest(template="empty",batch="slayers")
    public static void craftAndLearn(GameTestHelper t) {
        var owner=player(t);
        var other=player(t);
        var at=new BlockPos(2,1,2);
        t.setBlock(at,Blocks.CRAFTING_TABLE);
        var station=ContainerLevelAccess.create(t.getLevel(),t.absolutePos(at));
        var materials=List.of(Items.EMERALD,Items.GHAST_TEAR,
                BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(MOD_ID,"redcrag_scale")),
                Items.SLIME_BALL,Items.ENDER_PEARL,Items.GOLD_INGOT,Items.PRISMARINE_CRYSTALS);
        for (int i=0;i<7;i++) {
            var family=FAMILIES.get(i);
            var advanced=key(t,family,1);
            var peak=key(t,family,2);
            t.assertTrue(RealmRunes.candidate(owner,key(t,family,0),0) && !RealmRunes.candidate(owner,advanced,7)
                    && !RealmRunes.candidate(owner,advanced,15) && !RealmRunes.candidate(owner,peak,15),"gates "+family);
            var menu=new CraftingMenu(1,owner.getInventory(),station);
            owner.containerMenu=menu;
            var material=materials.get(i);
            var input=List.of(dev.theancientsouls.expedition.ExpeditionOres.RIME_GEM.get(),
                    dev.theancientsouls.potential.Potential.CRYSTAL.get(),Items.LAPIS_LAZULI,material,
                    Items.BOOK,material,Items.LAPIS_LAZULI,material,Items.LAPIS_LAZULI);
            for (int j=8;j>0;j--) menu.getSlot(j+1).set(new ItemStack(input.get(j)));
            t.assertTrue(!menu.getSlot(0).hasItem(),"missing expedition reagent "+family);
            menu.getSlot(1).set(new ItemStack(input.getFirst()));
            t.assertTrue(menu.getSlot(0).hasItem() && !RealmRunes.knows(owner,peak),"missing or taught by preview "+family);
            menu.clicked(0,0,ClickType.PICKUP,owner);
            var book=menu.getCarried();
            t.assertTrue(book.is(Items.ENCHANTED_BOOK) && EnchantmentHelper.getEnchantmentsForCrafting(book).getLevel(peak)==1
                    && RealmRunes.candidate(owner,peak,0) && !RealmRunes.candidate(other,peak,15)
                    && !RealmRunes.candidate(owner,advanced,15) && RealmRunes.revision(owner)==i+1,"private acquisition "+family);
            menu.setCarried(ItemStack.EMPTY);
            owner.closeContainer();
        }
        t.succeed();
    }
}
