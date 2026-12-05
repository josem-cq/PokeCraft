package com.jose.pokecraft.client.pokedex;

import com.jose.pokecraft.pokedex.EntityConfig;
import com.jose.pokecraft.pokedex.MobKind;
import com.jose.pokecraft.pokedex.MobStrength;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/** Filtros, criterio y dirección de orden de la PokéDex, con su lógica de filtrado y comparación. */
final class PokedexFilters {

    final Dropdown<MobKind> kind;
    /** Categoría de fortaleza (Muy Débil ... Legendario); sirve en Supervivencia y en Creativo. */
    final Dropdown<MobStrength> strength;
    final Dropdown<String> mod;
    final Dropdown<LockState> state;
    final Dropdown<Boolean> enabled;
    final Dropdown<SortKey> sort;
    boolean ascending = true;

    PokedexFilters(boolean creative, List<String> namespaces, Runnable onChange) {
        List<Dropdown.Option<MobKind>> kinds = new ArrayList<>();
        for (MobKind k : MobKind.values()) kinds.add(new Dropdown.Option<>(k, k.plainLabel()));
        kind = new Dropdown<>(Component.translatable("pokecraft.pokedex.filter.kind"), kinds, true, onChange);

        // Categorías de fortaleza, con su color en la lista (de la más débil a la más fuerte).
        List<Dropdown.Option<MobStrength>> strengths = new ArrayList<>();
        for (MobStrength s : MobStrength.values()) strengths.add(new Dropdown.Option<>(s, s.label()));
        strength = new Dropdown<>(Component.translatable("pokecraft.pokedex.filter.category"), strengths, true, onChange);

        List<Dropdown.Option<String>> mods = new ArrayList<>();
        for (String ns : namespaces) mods.add(new Dropdown.Option<>(ns, Component.literal(MobCatalog.modName(ns))));
        mod = new Dropdown<>(Component.translatable("pokecraft.pokedex.filter.mod"), mods, true, onChange);

        List<Dropdown.Option<LockState>> states = new ArrayList<>();
        for (LockState s : LockState.values()) states.add(new Dropdown.Option<>(s, s.label()));
        state = new Dropdown<>(Component.translatable("pokecraft.pokedex.filter.state"), states, true, onChange);

        List<Dropdown.Option<Boolean>> flags = new ArrayList<>();
        flags.add(new Dropdown.Option<>(Boolean.TRUE, Component.translatable("pokecraft.pokedex.enabled.true")));
        flags.add(new Dropdown.Option<>(Boolean.FALSE, Component.translatable("pokecraft.pokedex.enabled.false")));
        enabled = new Dropdown<>(Component.translatable("pokecraft.pokedex.filter.enabled"), flags, true, onChange);

        List<Dropdown.Option<SortKey>> sorts = new ArrayList<>();
        for (SortKey key : SortKey.values()) {
            // Sin progreso que consultar: "Estado de bloqueo" y "Fecha de descubierto" no tienen sentido en creativo.
            if (creative && (key == SortKey.STATE || key == SortKey.DISCOVERED)) continue;
            // El orden por fortaleza es solo de creativo.
            if (!creative && key == SortKey.STRENGTH) continue;
            sorts.add(new Dropdown.Option<>(key, key.label()));
        }
        sort = new Dropdown<>(Component.translatable("pokecraft.pokedex.sort"), sorts, false, onChange);
        sort.select(SortKey.NAME);
    }

    /** Deja todos los filtros sin selección (el orden no cambia). */
    void clearFilters() {
        kind.clear();
        strength.clear();
        mod.clear();
        state.clear();
        enabled.clear();
    }

    /** Si la entrada pasa todos los filtros (el texto de búsqueda y la pestaña los aplica la pantalla). */
    boolean matches(MobEntry entry, boolean unlocked, boolean searchTab, boolean canEdit) {
        if (!kind.selected().isEmpty() && !kind.selected().contains(entry.kind())) return false;
        // La categoría ya es visible en el color del nombre aunque el mob esté bloqueado, así que filtrar por ella
        // no revela nada nuevo (los bloqueados siguen mostrándose censurados).
        if (!strength.selected().isEmpty() && !strength.selected().contains(entry.strength())) return false;
        if (searchTab && !mod.selected().isEmpty() && !mod.selected().contains(entry.namespace())) return false;
        if (canEdit && !enabled.selected().isEmpty() && !enabled.selected().contains(EntityConfig.isEnabled(entry.id()))) return false;
        return state.selected().isEmpty() || state.selected().contains(unlocked ? LockState.UNLOCKED : LockState.LOCKED);
    }

    Comparator<MobEntry> comparator(Predicate<MobEntry> isUnlocked) {
        SortKey key = sort.single() == null ? SortKey.NAME : sort.single();

        Comparator<MobEntry> byName = Comparator.comparing(MobEntry::sortName, String.CASE_INSENSITIVE_ORDER);

        // Para los criterios con datos del mob, los bloqueados valen 0: así no se puede deducir nada de ellos.
        Comparator<MobEntry> inner = switch (key) {
            case NAME -> byName;
            case KIND -> Comparator.comparingInt(e -> e.kind().ordinal());
            case MOD -> Comparator.comparing((MobEntry e) -> MobCatalog.modName(e.namespace()), String.CASE_INSENSITIVE_ORDER);
            case STATE -> Comparator.comparingInt(e -> isUnlocked.test(e) ? 0 : 1);
            // Categoría (de Muy Débil a Legendario) y, dentro de cada una, por puntaje de fortaleza.
            case STRENGTH -> Comparator.comparingInt((MobEntry e) -> e.strength().ordinal())
                    .thenComparingDouble(MobEntry::strengthScore);
            case HEALTH -> Comparator.comparingDouble(e -> isUnlocked.test(e) ? e.health() : 0);
            case ARMOR -> Comparator.comparingDouble(e -> isUnlocked.test(e) ? e.armor() : 0);
            case DAMAGE -> Comparator.comparingDouble(e -> isUnlocked.test(e) ? e.damage() : 0);
            case DISCOVERED -> Comparator.comparingLong(e -> {
                ClientPokedexData.Discovery d = ClientPokedexData.get(e.id());
                return d == null ? 0L : d.tick();
            });
        };
        if (!ascending) inner = inner.reversed();

        if (key.lockedLast()) {
            Comparator<MobEntry> unlockedFirst = Comparator.comparingInt(e -> isUnlocked.test(e) ? 0 : 1);
            return unlockedFirst.thenComparing(inner).thenComparing(byName);
        }
        return inner.thenComparing(byName);
    }

    PokedexSession.State capture(@Nullable String tabKey, String search, int scrollRow) {
        SortKey key = sort.single() == null ? SortKey.NAME : sort.single();
        return new PokedexSession.State(tabKey, search,
                new LinkedHashSet<>(kind.selected()), new LinkedHashSet<>(strength.selected()),
                new LinkedHashSet<>(mod.selected()), new LinkedHashSet<>(state.selected()),
                new LinkedHashSet<>(enabled.selected()), key, ascending, scrollRow);
    }

    /** Restaura filtros y orden (sin disparar onChange); lo que ya no exista como opción se ignora. */
    void restore(PokedexSession.State saved) {
        kind.setSelected(saved.kinds());
        strength.setSelected(saved.strengths());
        mod.setSelected(saved.mods());
        state.setSelected(saved.states());
        enabled.setSelected(saved.enabled());
        sort.setSelected(Set.of(saved.sort()));
        ascending = saved.ascending();
    }
}
