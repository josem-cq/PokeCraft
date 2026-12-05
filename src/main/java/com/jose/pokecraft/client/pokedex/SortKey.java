package com.jose.pokecraft.client.pokedex;

import net.minecraft.network.chat.Component;

/** Criterios de orden de la PokéDex. */
public enum SortKey {
    NAME("name", false), KIND("kind", false), MOD("mod", false), STATE("state", false),
    STRENGTH("strength", false), HEALTH("health", true), ARMOR("armor", true), DAMAGE("damage", true), DISCOVERED("discovered", true);
 
    private final String key;
    /** Los criterios que usan datos del mob dejan siempre los bloqueados al final, sin revelar su orden. */
    private final boolean lockedLast;
 
    SortKey(String key, boolean lockedLast) {
        this.key = key;
        this.lockedLast = lockedLast;
    }
 
    /** Si es true, el criterio usa datos del mob y deja siempre los bloqueados al final. */
    boolean lockedLast() {
        return lockedLast;
    }

    Component label() {
        return Component.translatable("pokecraft.pokedex.sort." + key);
    }
}
