package com.jose.pokecraft.client.pokedex;

import com.jose.pokecraft.pokedex.MobKind;
import com.jose.pokecraft.pokedex.MobStrength;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

/**
 * Último estado de cada PokéDex (supervivencia y creativo por separado): pestaña, búsqueda, filtros, orden y scroll.
 * Vive solo en memoria del cliente y se borra al entrar y al salir de un mundo (singleplayer o multijugador),
 * de modo que dura mientras se siga en el mismo mundo.
 */
public final class PokedexSession {

    /** Copia inmutable del estado de una PokéDex. {@code tabKey == null} es la pestaña de Búsqueda. */
    record State(@Nullable String tabKey, String search,
                 Set<MobKind> kinds, Set<MobStrength> strengths, Set<String> mods,
                 Set<LockState> states, Set<Boolean> enabled,
                 SortKey sort, boolean ascending, int scrollRow) {}

    private static State survival;
    private static State creative;

    private PokedexSession() {}

    @Nullable
    static State get(boolean creativeVariant) {
        return creativeVariant ? creative : survival;
    }

    static void save(boolean creativeVariant, State state) {
        if (creativeVariant) creative = state;
        else survival = state;
    }

    /** Olvida el estado de ambas PokéDex (se llama al entrar y al salir de un mundo). */
    public static void clear() {
        survival = null;
        creative = null;
    }
}
