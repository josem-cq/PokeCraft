package com.jose.pokecraft.selftest;

/**
 * Un paso de la prueba de un mob. El motor llama a {@link #begin} una vez y luego a {@link #poll} cada tick hasta que
 * devuelve un veredicto (o se agota {@link #timeoutTicks()}).
 */
public abstract class SelfTestStep {

    /** Qué necesita el paso para poder ejecutarse; si falta, el motor lo marca SKIP. */
    public enum Need { NONE, BALL, RELEASE }

    public record Verdict(SelfTestStatus status, String detail) {
        public static Verdict pass(String detail) { return new Verdict(SelfTestStatus.PASS, detail); }
        public static Verdict warn(String detail) { return new Verdict(SelfTestStatus.WARN, detail); }
        public static Verdict fail(String detail) { return new Verdict(SelfTestStatus.FAIL, detail); }
        public static Verdict skip(String detail) { return new Verdict(SelfTestStatus.SKIP, detail); }
    }

    @FunctionalInterface
    public interface Check {
        Verdict run(SelfTestContext c) throws Exception;
    }

    private final String id;
    private final int timeoutTicks;
    private final Need need;

    protected SelfTestStep(String id, int timeoutTicks, Need need) {
        this.id = id;
        this.timeoutTicks = timeoutTicks;
        this.need = need;
    }

    /** Paso que se resuelve en el mismo tick. */
    public static SelfTestStep instant(String id, Need need, Check check) {
        return new SelfTestStep(id, 1, need) {
            @Override
            public Verdict poll(SelfTestContext c, int elapsed) throws Exception {
                return check.run(c);
            }
        };
    }

    public String id() { return id; }

    public int timeoutTicks() { return timeoutTicks; }

    public Need need() { return need; }

    public void begin(SelfTestContext c) throws Exception {}

    /** @return veredicto, o null para seguir esperando. */
    public abstract Verdict poll(SelfTestContext c, int elapsed) throws Exception;

    public Verdict onTimeout(SelfTestContext c) throws Exception {
        return Verdict.fail("tiempo agotado (" + timeoutTicks + " ticks)");
    }

    /** Se llama siempre al terminar el paso (también si falló). */
    public void cleanup(SelfTestContext c) {
        c.discardSubject();
        c.discardDummy();
        c.resetArena();
        c.clearHands();
        c.player.setShiftKeyDown(false);
    }
}
