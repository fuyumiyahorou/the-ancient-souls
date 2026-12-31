package dev.theancientsouls.check;

import dev.theancientsouls.balance.Rules;
import dev.theancientsouls.core.PlayerState;
import dev.theancientsouls.survival.Survival;
import dev.theancientsouls.survival.ThermalExposure;
import dev.theancientsouls.world.Climate;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.BlockHitResult;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Disposable chamber at the calibration start, independent of the survival opening route. */
final class ColdCheck {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final float INITIAL = 35.5f;
    private static CompletableFuture<Integer> pending;
    private static BlockPos spawn, fire;
    private static int phase, ticks, nextSample;
    private static float outside, closed, open, water;
    private static boolean sent;

    private static Item item(String id) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("the_ancient_souls",id));
    }

    static boolean tick(Minecraft mc) {
        expect(++ticks < 500, "cold chamber timeout " + phase);
        if (pending != null) {
            if (!pending.isDone()) return false;
            int next = pending.join();
            if (next != phase) sent = false;
            phase = next;
            if (phase == 6) return true;
        }
        if (phase == 4 || phase == 5) {
            var hand = phase == 4 ? Items.SNOWBALL : item("flask");
            if (!sent && mc.player.getMainHandItem().is(hand) && mc.level.getBlockState(fire).is(Blocks.CAMPFIRE)) {
                var aim = fire.getCenter().add(0,-.06,0);
                OpeningCheck.aim(mc.player,aim);
                var hit = new BlockHitResult(aim,Direction.UP,fire,false);
                expect(mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,hit).consumesAction(),"client melt");
                sent = true;
            }
        }
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        pending = server.submit(() -> step(server.getPlayerList().getPlayer(id)));
        return false;
    }

    private static void reset(ServerPlayer p) {
        PlayerState.vitals(p).putFloat("temperature",INITIAL);
        nextSample = (p.tickCount / 20 + 1) * 20;
    }

    private static void door(ServerPlayer p,boolean open) {
        var state = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.OPEN,open);
        p.serverLevel().setBlock(spawn.east(2),state,FLAGS);
        p.serverLevel().setBlock(spawn.east(2).above(),state.setValue(DoorBlock.HALF,DoubleBlockHalf.UPPER),FLAGS);
    }

    private static int step(ServerPlayer p) {
        var level = p.serverLevel();
        long seed = level.getSeed();
        var v = PlayerState.vitals(p);
        expect(p.isAlive() && p.gameMode.getGameModeForPlayer().isSurvival(),"need live survival observer");
        if (phase == 0) {
            int y = switch ((int)seed) {
                case 10 -> 88;
                case 24 -> 77;
                case 25 -> 109;
                default -> throw new IllegalArgumentException("cold seed "+seed);
            };
            spawn = new BlockPos(0,y,0);
            expect(seed == Long.getLong("tas.seedNumber",0) && p.blockPosition().equals(spawn)
                    && Climate.season(level,spawn)==Climate.Season.LONG_WINTER
                    && level.canSeeSky(spawn) && p.getInventory().isEmpty(),"cold spawn changed "+p.blockPosition());
            outside = ThermalExposure.environment(p);
            reset(p);
            return 1;
        }
        expect(p.blockPosition().equals(spawn) && !p.isInWater(),"moved from chamber "+p.position());
        if (phase <= 3) {
            if (p.tickCount < nextSample) return phase;
            float body = v.getFloat("temperature");
            float air = ThermalExposure.environment(p);
            expect(p.tickCount < nextSample + 20 && Math.abs(body-Survival.nextTemperature(INITIAL,air)) < .002,
                    "temperature tick "+phase+" body="+body+" air="+air+" tick="+p.tickCount);
            System.out.println("TAS_COLD_SAMPLE seed="+seed+" at="+spawn.toShortString()+" biome="
                    +level.getBiome(spawn).unwrapKey().orElseThrow().location()+" season="+Climate.season(level,spawn)
                    +" phase="+(phase==1?"outside":phase==2?"closed":"open")+" air="+air
                    +" bodyBefore="+INITIAL+" bodyAfter="+body+" measurementTicks=20");
            if (phase == 1) {
                for (var at:BlockPos.betweenClosed(spawn.offset(-2,-1,-2),spawn.offset(2,3,2))) {
                    boolean wall = Math.abs(at.getX())==2 || Math.abs(at.getZ())==2
                            || at.getY()<spawn.getY() || at.getY()==spawn.getY()+3;
                    expect(!level.getBlockState(at).hasBlockEntity(),"occupied calibration chamber");
                    level.setBlock(at,(wall ? Blocks.OAK_PLANKS : Blocks.AIR).defaultBlockState(),FLAGS);
                }
                // A hill can bury the east wall (notably seed 24). Leave the doorway facing
                // actual outside air rather than a solid bank or a second sealed compartment.
                for (var at:BlockPos.betweenClosed(spawn.east(3),spawn.east(5).above(5))) {
                    expect(!level.getBlockState(at).hasBlockEntity(),"occupied chamber approach");
                    level.setBlock(at,Blocks.AIR.defaultBlockState(),FLAGS);
                }
                door(p,false);
                closed = ThermalExposure.environment(p);
                reset(p);
                return 2;
            }
            if (phase == 2) {
                door(p,true);
                open = ThermalExposure.environment(p);
                reset(p);
                return 3;
            }
            expect(closed >= 12 && closed > outside && closed > open && open < 12,
                    "invalid chamber comparison "+outside+"/"+closed+"/"+open);
            fire = spawn.west();
            level.setBlock(fire,Blocks.CAMPFIRE.defaultBlockState(),Block.UPDATE_ALL);
            water = 6;
            v.putFloat("water",water);
            p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.SNOWBALL));
            return 4;
        }
        if (phase == 4) {
            if (p.getMainHandItem().is(Items.SNOWBALL)) return 4;
            var delta = Survival.water(p)-water;
            int expected = (Rules.forPlayer(p).waterPerDrink()+1)/2;
            expect(delta>expected-.1 && delta<=expected && p.getInventory().countItem(Items.SNOWBALL)==0
                    && v.contains("nextSip"),"snowball use lost or thrown "+delta);
            if (level.getGameTime()<v.getLong("nextSip")) return 4;
            System.out.println("TAS_COLD_SIP seed="+seed+" consumed=1 waterBefore="+water+" waterAfterCooldown="+Survival.water(p));
            p.getInventory().setItem(9,new ItemStack(Items.SNOWBALL,4));
            p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(item("flask")));
            water = Survival.water(p);
            return 5;
        }
        if (!p.getMainHandItem().is(item("clean_water"))) return 5;
        expect(p.getInventory().countItem(Items.SNOWBALL)==0 && p.getInventory().countItem(item("flask"))==0
                && p.getInventory().countItem(item("clean_water"))==1 && Survival.water(p)<=water
                && v.getInt("thirst")==0 && v.getInt("parasites")==0,"invalid flask fill");
        System.out.println("TAS_COLD_OK seed="+seed+" outside="+outside+" closed="+closed+" open="+open
                +" flaskUsed=1 snowballsUsed=4 cleanWater=1 thirst=0 parasites=0");
        return 6;
    }
}
