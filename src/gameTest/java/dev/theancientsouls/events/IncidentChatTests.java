package dev.theancientsouls.events;

import dev.theancientsouls.events.EventTestsFixture.Participant;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class IncidentChatTests {
    private IncidentChatTests() {}

    @GameTest(template="empty",batch="event_local_chat")
    public static void incidentChatOnlyOncePerPlayerAndPhase(GameTestHelper t) {
        try (var f=new EventTestsFixture(t,EventKind.HUNT); var p=new Participant(f,"ChatGuard");
             var guest=new Participant(f,"ChatWitness")) {
            f.unlock();
            p.eventChat.clear();
            guest.eventChat.clear();
            t.assertTrue(Incidents.start(p,Incidents.Type.INVASION),"open night invasion");
            var site=f.data().incident;
            for (int i=0;i<4;i++) WorldEvents.step(f.server);
            t.assertTrue(p.eventChat.equals(List.of("warning")) && guest.eventChat.equals(p.eventChat),
                    "repeated warning or action bar "+p.eventChat+" / "+guest.eventChat);
            f.data().incident=new Incidents.Site(site.id(),site.type(),site.center(),site.radius(),f.now(),f.now()+2000);
            for (int i=0;i<3;i++) {
                WorldEvents.step(f.server);
                p.setPos(f.pos.east(site.radius()+1).getBottomCenter());
                WorldEvents.step(f.server);
                p.setPos(f.pos.getBottomCenter());
            }
            WorldEvents.step(f.server);
            f.data().incident=new Incidents.Site(site.id(),site.type(),site.center(),site.radius(),f.now()-1,f.now());
            WorldEvents.step(f.server);
            WorldEvents.step(f.server);
            t.assertTrue(p.eventChat.equals(List.of("warning","active","left","ended"))
                    && guest.eventChat.equals(List.of("warning","active","ended")),
                    "boundary, expiry or unrelated recipient "+p.eventChat+" / "+guest.eventChat);
            t.assertTrue(Incidents.start(p,Incidents.Type.INVASION) && p.eventChat.size()==5
                    && p.eventChat.getLast().equals("warning"),"new event lost warning "+p.eventChat);
            WorldEvents.stop(f.world);
        }
        t.succeed();
    }
}
