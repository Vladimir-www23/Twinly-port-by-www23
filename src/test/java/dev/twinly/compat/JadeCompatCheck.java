package dev.twinly.compat;

/** Checks the exact reflective method contract and pin-aware native call order. */
public final class JadeCompatCheck {
    public static final class Fixture {
        static final Fixture INSTANCE = new Fixture();
        static boolean pinned;
        static String events = "";
        public static Fixture tickHandler() { return INSTANCE; }
        public void clearState() { events += "state"; }
        public static void clearLingerTooltip() { events += "linger/"; }
        public static boolean isPinned() { return pinned; }
    }
    public static void main(String[] args) throws Exception {
        var type = Fixture.class;
        var hooks = new JadeCompat.Hooks(
                JadeCompat.Hooks.expect(type, "tickHandler", type, true),
                JadeCompat.Hooks.expect(type, "clearState", void.class, false),
                JadeCompat.Hooks.expect(type, "clearLingerTooltip", void.class, true),
                JadeCompat.Hooks.expect(type, "isPinned", boolean.class, true));
        Fixture.pinned = true;
        hooks.clear();
        if (!Fixture.events.isEmpty()) throw new AssertionError("pinned tooltip modified");
        Fixture.pinned = false;
        hooks.clear();
        if (!Fixture.events.equals("linger/state")) throw new AssertionError("wrong native order");
        try {
            JadeCompat.Hooks.expect(type, "clearState", boolean.class, true);
            throw new AssertionError("wrong signature accepted");
        } catch (NoSuchMethodException expected) {}
    }
}
