package dev.theancientsouls.check;

import java.util.Set;
import java.util.TreeSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import net.neoforged.neoforge.common.NeoForge;

import static dev.theancientsouls.check.SaveCheck.expect;

/** In the disposable client only. A channel callback is evidence of playback, not a microphone measurement. */
final class CueCheck {
    private static int ticks;
    private static volatile boolean playing;
    private static SimpleSoundInstance probe;

    private static void started(PlaySoundSourceEvent event) {
        if (event.getSound() == probe && event.getChannel().playing()) playing=true;
    }

    static boolean tick(Minecraft mc) {
        if (mc.screen!=null || mc.player.tickCount<15) return false;
        if (ticks++==0) {
            var names = new TreeSet<>(Set.of(System.getProperty("tas.audioCues","").split(",")));
            expect(names.containsAll(Set.of("SHIELD_BLOCK","AMETHYST_BLOCK_CHIME","WARDEN_HEARTBEAT",
                    "PLAYER_ATTACK_SWEEP","PLAYER_ATTACK_STRONG","WOLF_HOWL","BLAZE_AMBIENT","ENDERMAN_AMBIENT")),
                    "missing gameplay cues "+names);
            var random=RandomSource.create(77113);
            var samples=new TreeSet<String>();
            for (String name:names) {
                try {
                    var raw=SoundEvents.class.getField(name).get(null);
                    var cue=(SoundEvent)(raw instanceof Holder<?> h ? h.value() : raw);
                    var id=cue.getLocation();
                    var pool=mc.getSoundManager().getSoundEvent(id);
                    expect(BuiltInRegistries.SOUND_EVENT.get(id)==cue && pool!=null && pool.getWeight()>0,"unknown "+name);
                    for (int i=0;i<8;i++) {
                        var sound=pool.getSound(random);
                        var path=sound.getPath();
                        expect(sound!=SoundManager.EMPTY_SOUND && sound!=SoundManager.INTENTIONALLY_EMPTY_SOUND,"empty "+id);
                        if (samples.add(path.toString())) try (var stream=mc.getResourceManager().open(path)) {
                            expect(stream.read()=='O' && stream.read()=='g' && stream.read()=='g' && stream.read()=='S',"invalid "+path);
                        }
                    }
                } catch (ReflectiveOperationException | java.io.IOException failure) {
                    throw new IllegalStateException("TAS_CHECK_FAIL sound "+name,failure);
                }
            }
            System.out.println("TAS_CUES_OK registered="+names.size()+" sampledOgg="+samples.size()+" fields="+names);
            if (!Boolean.getBoolean("tas.testAudio")) return true;
            NeoForge.EVENT_BUS.addListener(CueCheck::started);
            probe=SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_CHIME,1f,.12f);
            mc.getSoundManager().play(probe);
        }
        expect(ticks<100,"no active audio channel");
        if (playing && ticks>=22) {
            System.out.println("TAS_CUE_PLAYED id="+probe.getLocation()+" channelPlaying=true volume=0.12");
            return true;
        }
        return false;
    }
}
