package dev.theancientsouls.workshop;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static dev.theancientsouls.TheAncientSouls.MOD_ID;

@GameTestHolder(MOD_ID)
@PrefixGameTestTemplate(false)
public final class WorkshopCommandTests {
    private static final String PREFIX = "/tasworkshop rune ";
    private static final String ID = MOD_ID + ":advanced_sharpness";
    private WorkshopCommandTests() {}

    private static final class Output implements CommandSource {
        final List<Component> lines = new ArrayList<>();
        final List<Integer> results = new ArrayList<>();

        @Override public void sendSystemMessage(Component message) { lines.add(message); }
        @Override public boolean acceptsSuccess() { return true; }
        @Override public boolean acceptsFailure() { return true; }
        @Override public boolean shouldInformAdmins() { return false; }

        CommandSourceStack source(GameTestHelper t, int permission) {
            return t.getLevel().getServer().createCommandSourceStack().withPermission(permission)
                    .withSource(this).withCallback((success, value) -> results.add(value));
        }
    }

    @GameTest(template = "empty", batch = "workshop_command")
    public static void dispatchRuneDiagnostics(GameTestHelper t) {
        var commands = t.getLevel().getServer().getCommands();
        var admin = new Output();
        commands.performPrefixedCommand(admin.source(t, 2), PREFIX + ID);
        t.assertTrue(admin.results.equals(List.of(1)) && admin.lines.size() == 1
                && admin.lines.getFirst().getString().equals(ID + " tier=advanced, family=minecraft:sharpness, shape=hook, cap=10"),
                "incorrect rune diagnostics " + admin.results + " " + admin.lines);

        var denied = new Output();
        var source = denied.source(t, 1);
        commands.performPrefixedCommand(source, PREFIX + ID);
        t.assertTrue(commands.getDispatcher().parse((PREFIX + ID).substring(1), source).getReader().getCursor() == 0
                && denied.results.isEmpty() && !denied.lines.isEmpty()
                && denied.lines.stream().noneMatch(line -> line.getString().contains("tier=")),
                "level-one source could dispatch or see diagnostics " + denied.lines);

        var missing = new Output();
        String id = MOD_ID + ":missing_diagnostic_rune";
        commands.performPrefixedCommand(missing.source(t, 2), PREFIX + id);
        var failure = Component.translatable("workshop." + MOD_ID + ".unconfigured", id);
        t.assertTrue(missing.results.equals(List.of(0)) && missing.lines.size() == 1
                && missing.lines.getFirst().getSiblings().contains(failure),
                "missing ID did not return the specific diagnostic " + missing.results + " " + missing.lines);
        t.succeed();
    }
}
