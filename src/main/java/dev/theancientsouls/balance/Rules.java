package dev.theancientsouls.balance;

import net.minecraft.world.entity.player.Player;

/** Complete immutable snapshot. Client and integrated server never use each other's copy. */
public record Rules(int animalSouls, int enemySouls, int eliteSouls, int bossSouls,
        int skillBase, int perkBase, int blocksPerLevel, int maxFare, int anvilPercent,
        int waterPerDrink, int waterSeconds, int thirstPercent, int infectionPercent, int parasiteHitPercent,
        int heavyCost, int dodgeCost, int sprintPerSecond, int regenPerSecond, int regenDelayTicks) {
    public static final Rules DEFAULTS = new Rules(1,4,16,80,10,60,1000,5,100,4,90,25,3,25,20,25,6,12,20);

    public Rules {
        RuleCodec.validate(animalSouls,enemySouls,eliteSouls,bossSouls,skillBase,perkBase,blocksPerLevel,
                maxFare,anvilPercent,waterPerDrink,waterSeconds,thirstPercent,infectionPercent,parasiteHitPercent,
                heavyCost,dodgeCost,sprintPerSecond,regenPerSecond,regenDelayTicks);
    }

    public static Rules server() { return Balance.active(); }
    public static Rules client() { return Balance.remote(); }
    public static Rules forPlayer(Player player) {
        return player.level().isClientSide() ? client() : server();
    }

    public int fare(double horizontalDistance) {
        return Math.clamp((int)Math.ceil(horizontalDistance/blocksPerLevel),1,maxFare);
    }

    public int price(boolean perk, int targetLevel) {
        return Math.clamp((long)(perk ? perkBase : skillBase)*targetLevel,0,Integer.MAX_VALUE);
    }

    public int anvilFee(int targetLevel, int rarity) {
        // The maximum possible stored level is 255. Saturate before multiplying by percent.
        long level = Math.clamp(targetLevel,1,255);
        long raw = Math.min(3276700L,level*level*Math.max(1,rarity));
        return (int)Math.min(32767L,Math.ceilDiv(raw*anvilPercent,100L));
    }

    public Rules withAnvilPercent(int percent) {
        return new Rules(animalSouls,enemySouls,eliteSouls,bossSouls,skillBase,perkBase,blocksPerLevel,maxFare,
                percent,waterPerDrink,waterSeconds,thirstPercent,infectionPercent,parasiteHitPercent,
                heavyCost,dodgeCost,sprintPerSecond,regenPerSecond,regenDelayTicks);
    }
}
