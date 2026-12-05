package com.jose.pokecraft.client.pokedex;

import net.minecraft.network.chat.Component;

/** Estado de bloqueo de un mob en la PokéDex (filtro "Estado"). */
public enum LockState {
    LOCKED("locked"), UNLOCKED("unlocked");
 
    private final String key;
 
    LockState(String key) {
        this.key = key;
    }
 
    Component label() {
        return Component.translatable("pokecraft.pokedex.state." + key);
    }
}
