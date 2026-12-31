package dev.theancientsouls.check;

import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.survival.Survival;
import dev.theancientsouls.survival.ThermalExposure;
import dev.theancientsouls.world.Oasis;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.entity.item.ItemEntity;

import static dev.theancientsouls.check.OasisSurvey.*;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Exercise a generated pool. Only a campfire and a charcoal are provided as inventory fixtures. */
final class OasisWater {
    private static int phase,ticks;
    private static float sun,under,before;
    private static BlockPos clay;
    private static int thirst,parasites;
    private static Item item(String id) {
        return BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath("the_ancient_souls",id)).orElseThrow();
    }

    private static void move(ServerPlayer p,BlockPos feet) {
        p.teleportTo(p.serverLevel(),feet.getX()+.5,feet.getY(),feet.getZ()+.5,0,15);
        p.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        p.fallDistance=0;
        p.connection.resetPosition();
    }

    private static void start(ServerPlayer p) {
        expect(p.getInventory().isEmpty(),"oasis inventory at start");
        move(p,bank);
        p.setGameMode(GameType.SURVIVAL);
        p.getInventory().setItem(6,new ItemStack(Items.CAMPFIRE));
        p.getInventory().setItem(7,new ItemStack(Items.CHARCOAL));
        p.inventoryMenu.broadcastChanges();
        PlayerState.vitals(p).putFloat("water",5);
        PlayerState.vitals(p).putFloat("temperature",37.8f);
        for (var d:Direction.Plane.HORIZONTAL) {
            var candidate=spring.relative(d).below();
            if(p.level().getBlockState(candidate).is(Blocks.CLAY)) {clay=candidate;break;}
        }
        expect(clay!=null,"no shallow clay in pool");
        p.getPersistentData().putLong(TAG+"_clay",clay.asLong());
        expect(p.level().getBlockState(clay).is(Blocks.CLAY),"no harvestable clay");
    }

    private static void build(ServerPlayer p) {
        var inv=p.getInventory();
        expect(inv.countItem(Items.CLAY_BALL)==4,"clay yield "+inv.countItem(Items.CLAY_BALL));
        OpeningCheck.craft(p,Items.CLAY_BALL,Items.CLAY_BALL,Items.CLAY_BALL);
        expect(inv.countItem(Items.CLAY_BALL)==1 && inv.countItem(item("clay_flask"))==1,"clay flask");
        OpeningCheck.select(p,s->s.is(Items.CAMPFIRE));
        for(var at:BlockPos.withinManhattan(bank,2,1,2)) {
            if(at.distSqr(bank)<1 || at.distSqr(bank)>5 || at.distSqr(water)<=1
                    ||!VillageSurvey.clear(p.serverLevel(),at)||!p.level().getFluidState(at.below()).isEmpty()
                    ||at.getY()<spring.getY()+1||!p.level().getEntities(p,new AABB(at)).isEmpty()) continue;
            OpeningCheck.use(p,at.below());
            if(!p.level().getBlockState(at).is(Blocks.CAMPFIRE))continue;
            camp=at.immutable();
            break;
        }
        expect(camp!=null,"place campfire");
        OpeningCheck.select(p,s->s.is(item("clay_flask")));
        OpeningCheck.use(p,camp);
        p.getPersistentData().putLong(TAG+"_camp",camp.asLong());
        System.out.println("TAS_OASIS_CLAY block="+clay+" balls=4 spare=1 kiln="+camp);
    }

    private static void lifted(ServerPlayer p,String name) {
        var entities=p.level().getEntitiesOfClass(ItemEntity.class,new AABB(camp).inflate(2),i->i.getItem().is(item(name)));
        if(!entities.isEmpty()) {
            var item=entities.getFirst();
            if (p.distanceToSqr(item)<6 && !item.hasPickUpDelay()) item.playerTouch(p);
            else if (!item.blockPosition().equals(camp)) move(p,item.blockPosition());
        }
    }

    private static void returnToBank(ServerPlayer p) {
        move(p,bank);
        OpeningCheck.select(p,s->s.is(item("flask")));
    }

    static void audit(ServerPlayer p) {
        var data=p.getPersistentData();
        expect(data.contains(TAG)&&data.contains(TAG+"_camp"),"missing saved inspection points");
        spring=BlockPos.of(data.getLong(TAG));
        camp=BlockPos.of(data.getLong(TAG+"_camp"));
        var level=p.serverLevel();
        expect(spring.equals(Oasis.locate(level.getChunkAt(spring))),"spring lost");
        expect(data.contains(TAG+"_clay")&&!level.getBlockState(BlockPos.of(data.getLong(TAG+"_clay"))).is(Blocks.CLAY),"clay regenerated");
        expect(CampfireBlock.isLitCampfire(level.getBlockState(camp)),"campfire lost");
        expect(p.getInventory().countItem(item("flask"))==1&&p.getInventory().countItem(Items.CLAY_BALL)==1
                &&p.getInventory().countItem(Items.CHARCOAL)==0&&Survival.water(p)>14,"inventory/hydration after restart");
        System.out.println("TAS_OASIS_RELOAD spring="+spring+" harvested=1 campfire=true flask=1 water="+Survival.water(p));
        p.setGameMode(GameType.SPECTATOR);
        camera(p,true);
    }

    private static void readyToDrink(ServerPlayer p) {
        OpeningCheck.select(p,s->s.is(item("clean_water")));
        before=Survival.water(p);
        var v=PlayerState.vitals(p);
        thirst=v.getInt("thirst");
        parasites=v.getInt("parasites");
    }

    private static void clean(ServerPlayer p,boolean filtered) {
        var v=PlayerState.vitals(p);
        expect(Survival.water(p)>before+3.5f && Survival.water(p)<=before+4.01f
                && v.getInt("thirst")<=thirst && v.getInt("parasites")<=parasites,"purification added risk or missing hydration");
        expect(p.getInventory().countItem(item("flask"))==1 && p.getInventory().countItem(item("raw_water"))==0
                &&p.getInventory().countItem(item("clean_water"))==0,"flask count");
        System.out.println("TAS_OASIS_DRINK mode="+(filtered?"filtered":"boiled")+" before="+before+" after="+Survival.water(p)+" returned=1");
    }

    static boolean tick(Minecraft mc) {
        var p=mc.player;
        mc.options.keyUse.setDown(false);
        mc.options.keyShift.setDown(false);
        expect(++ticks<520 && p.isAlive(),"water stage="+phase+" pos="+p.blockPosition()+" held="+p.getMainHandItem());
        switch(phase) {
            case 0 -> {
                mc.options.hideGui=false;
                run(mc,OasisWater::start);
            }
            case 1 -> {
                if(ticks<18 || !p.blockPosition().equals(bank))return false;
                run(mc,u->{sun=ThermalExposure.environment(u);move(u,shade);});
            }
            case 2 -> {
                if(ticks<16)return false;
                run(mc,u->{under=ThermalExposure.environment(u);move(u,clay.above());});
            }
            case 3 -> {
                if(ticks<16 || !p.isInWater())return false;
                run(mc,u->{
                    float wet=ThermalExposure.environment(u);
                    System.out.println("TAS_OASIS_AIR sun="+sun+" shade="+under+" wet="+wet+" shade_pos="+shade+" bank="+bank);
                    expect(sun>under+3&&wet<sun-6&&u.isInWater(),"shelter or cooling");
                    move(u,bank);
                });
            }
            case 4 -> {
                if(ticks<13||!p.blockPosition().equals(bank))return false;
                OpeningCheck.aim(p,water.getCenter());
                mc.options.keyShift.setDown(true);
                if(ticks==22)mc.options.keyUse.setDown(true);
                if(ticks<31)return false;
                run(mc,u->{
                    expect(Survival.water(u)>8.5f&&Survival.water(u)<=9 && PlayerState.vitals(u).contains("nextSip"),"empty hand sip "+Survival.water(u));
                    System.out.println("TAS_OASIS_SIP source="+water+" water="+Survival.water(u));
                    move(u,clay.above());
                });
            }
            case 5 -> {
                if(ticks<10)return false;
                OpeningCheck.aim(p,clay.getCenter());
                if(mc.level.getBlockState(clay).is(Blocks.CLAY)){
                    // Mirror the normal survival packets. With an unfocused window the client
                    // otherwise aborts continuous mining between simulated mouse ticks.
                    if(ticks==15 || ticks==45) {
                        var action=ticks==15?ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK
                                :ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK;
                        expect(p.canInteractWithBlock(clay,0)&&p.getMainHandItem().isEmpty(),"clay reach or empty hand");
                        p.connection.send(new ServerboundPlayerActionPacket(action,clay,Direction.UP));
                    }
                    return false;
                }
            }
            case 6 -> {
                if(p.getInventory().countItem(Items.CLAY_BALL)!=4)return false;
                run(mc,u->move(u,bank));
            }
            case 7 -> {
                if(ticks<12||!p.blockPosition().equals(bank))return false;
                run(mc,OasisWater::build);
            }
            case 8,14 -> {
                OpeningCheck.aim(p,camp.getCenter());
                if(ticks<30)return false;
                if(ticks==30)photo(mc,phase==8?"clay":"boil");
                String name=phase==8?"flask":"clean_water";
                if(p.getInventory().countItem(item(name))==0){
                    if(ticks>165&&ticks%10==0)run(mc,u->lifted(u,name));
                    return false;
                }
                if(phase==8)run(mc,OasisWater::returnToBank);
                else run(mc,u->{move(u,bank);readyToDrink(u);});
            }
            case 9,17 -> {
                if(!p.getMainHandItem().is(item("raw_water"))){
                    if(!p.blockPosition().equals(bank)) {
                        if(ticks%15==0)run(mc,u->{
                            System.out.println("TAS_OASIS_BANK stage="+phase+" from="+u.position()+" to="+bank);
                            move(u,bank);
                        });
                        return false;
                    }
                    if(!p.getMainHandItem().is(item("flask")))return false;
                    OpeningCheck.aim(p,water.getCenter());
                    if(ticks<20)return false;
                    mc.options.keyUse.setDown(true);
                }
            }
            case 10,18 -> {
                if(ticks<8||!p.getMainHandItem().is(item("raw_water")))return false;
                if(phase==10)photo(mc,"flask");
                else run(mc,u->{
                    OpeningCheck.craft(u,item("raw_water"),Items.CHARCOAL);
                    expect(u.getInventory().countItem(Items.CHARCOAL)==0,"unspent charcoal");
                    readyToDrink(u);
                });
            }
            case 11 -> run(mc,u->{
                expect(u.blockPosition().equals(bank),"moved before boiling "+u.blockPosition());
                OpeningCheck.use(u,camp);
            });
            case 12 -> {
                if(ticks<12)return false;
                run(mc,u->expect(u.getInventory().countItem(item("raw_water"))==0
                        && CampfireBlock.isLitCampfire(u.level().getBlockState(camp)),"raw flask not accepted"));
            }
            case 13 -> {
                if(!mc.level.getBlockState(camp).is(Blocks.CAMPFIRE))return false;
                OpeningCheck.aim(p,camp.getCenter());
            }
            case 15,19 -> {
                // Keep holding use through the drinking animation without targeting the
                // pool again when the empty flask returns to the active slot.
                p.setXRot(-60);
                if(ticks==10||ticks==60)run(mc,u->System.out.println("TAS_OASIS_READY stage="+phase
                        +" hand="+u.getMainHandItem()+" water="+Survival.water(u)+" pos="+u.position()));
                if(ticks<12)return false;
                if(p.getMainHandItem().is(item("clean_water"))) {
                    mc.options.keyUse.setDown(true);
                    return false;
                }
                if(!p.getMainHandItem().is(item("flask")))return false;
            }
            case 16 -> run(mc,u->{clean(u,false);returnToBank(u);});
            case 20 -> run(mc,u->clean(u,true));
            case 21 -> {
                System.out.println("TAS_OASIS_OK reopened=false");
                return true;
            }
        }
        phase++;ticks=0;
        return false;
    }
}
