package com.jose.pokecraft.selftest;

/** Resultado de un paso o de un mob del selftest. FAIL > WARN > PASS > SKIP. */
public enum SelfTestStatus {
    SKIP(0), PASS(1), WARN(2), FAIL(3);

    private final int rank;

    SelfTestStatus(int rank) {
        this.rank = rank;
    }

    /** El peor de los dos resultados. */
    public SelfTestStatus worse(SelfTestStatus other) {
        return other.rank > rank ? other : this;
    }
}
