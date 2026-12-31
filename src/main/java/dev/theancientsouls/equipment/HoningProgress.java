package dev.theancientsouls.equipment;

/** Immutable per-part growth. A ready choice stays ready until spent at the table. */
record HoningProgress(int practice, int keen, int resilient, int reinforcement, int specialty) {
    private static final int MAX_CHOICES = 3;
    private static final int MAX_REINFORCEMENT = 5;

    HoningProgress(int practice, int keen, int resilient, int reinforcement) {
        this(practice,keen,resilient,reinforcement,0);
    }

    HoningProgress {
        keen = Math.clamp(keen, 0, MAX_CHOICES);
        resilient = Math.clamp(resilient, 0, MAX_CHOICES - keen);
        specialty = Math.clamp(specialty, 0, MAX_CHOICES - keen - resilient);
        reinforcement = Math.clamp(reinforcement, 0, MAX_REINFORCEMENT);
        practice = Math.clamp(practice, 0, goal(keen + resilient + specialty));
    }

    private static int goal(int choices) {
        return choices == MAX_CHOICES ? 0 : 20 * (choices + 1);
    }

    int target() { return goal(keen + resilient + specialty); }
    boolean ready() { return target() > 0 && practice == target(); }
    int cost() { return reinforcement < MAX_REINFORCEMENT ? reinforcement + 1 : 0; }
    int powerPercent() { return reinforcement * 4 + keen * 3; }
    int arrowDamagePercent() { return reinforcement * 5 + keen * 8; }
    int headDurabilityPercent() { return reinforcement * 6; }
    int headPowerPercent() { return headDurabilityPercent() + keen * 3; }
    int preservationPercent() { return resilient * 10; }

    HoningProgress gain() {
        return practice >= target() ? this : new HoningProgress(practice + 1, keen, resilient, reinforcement,specialty);
    }

    HoningProgress hone(boolean durability) {
        if (!ready()) return this;
        return new HoningProgress(0, keen + (durability ? 0 : 1), resilient + (durability ? 1 : 0), reinforcement,specialty);
    }

    HoningProgress specialize() {
        return ready() ? new HoningProgress(0,keen,resilient,reinforcement,specialty+1) : this;
    }

    HoningProgress reinforce(int count) {
        if (cost() == 0 || count < cost()) return this;
        return new HoningProgress(practice, keen, resilient, reinforcement + 1,specialty);
    }
}
