package dev.theancientsouls.workshop;

/** Only for synchronous GameTests on the server thread. Restores the exact previous snapshot. */
public final class WorkshopFixture {
    private WorkshopFixture() {}

    public static void run(WorkshopRules rules, Runnable action) {
        var prior = Workshop.active;
        try {
            Workshop.active = rules;
            action.run();
        } finally {
            Workshop.active = prior;
        }
    }
}
