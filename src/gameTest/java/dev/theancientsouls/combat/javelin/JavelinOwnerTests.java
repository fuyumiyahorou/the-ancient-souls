package dev.theancientsouls.combat.javelin;

import dev.theancientsouls.TheAncientSouls;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.common.util.FakePlayer;

@GameTestHolder(TheAncientSouls.MOD_ID)
@PrefixGameTestTemplate(false)
public final class JavelinOwnerTests {
    @GameTest(template="empty")
    public static void unloadedOwnerRetainsPickup(GameTestHelper t) {
        var profile=new GameProfile(UUID.randomUUID(),"thrower");
        var owner=new FakePlayer(t.getLevel(),profile);
        var other=new FakePlayer(t.getLevel(),new GameProfile(UUID.randomUUID(),"stranger"));
        other.setGameMode(GameType.SURVIVAL);
        var stack=FieldJavelin.ITEM.toStack();
        stack.setDamageValue(1);
        var launched=new JavelinProjectile(owner,stack,false);
        var shot=new JavelinProjectile(FieldJavelin.PROJECTILE.get(),t.getLevel());
        shot.load(launched.saveWithoutId(new CompoundTag()));
        t.assertTrue(shot.getOwner()==null && !shot.tryPickup(other) && other.getInventory().isEmpty(),
                "unresolved owner was treated as public loot");
        var again=new FakePlayer(t.getLevel(),profile);
        again.setGameMode(GameType.SURVIVAL);
        t.assertTrue(shot.tryPickup(again) && again.getInventory().getItem(0).getDamageValue()==1,
                "same UUID unable to recover worn spear");
        t.succeed();
    }
}
