package com.glisco.deathlog.storage;

import com.glisco.deathlog.client.DeathInfo;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;

public interface DeathLogStorage {

    List<DeathInfo> getDeathInfoList(@Nullable UUID profile);

    void delete(DeathInfo info, @Nullable UUID profile, HolderLookup.Provider wrapperLookup);

    void store(Component deathMessage, Player player, HolderLookup.Provider wrapperLookup);

    void restore(int index, @Nullable UUID profile, HolderLookup.Provider wrapperLookup);

}
