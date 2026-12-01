package org.wwss.addon.events;

import net.minecraft.entity.player.PlayerEntity;

public final class TravelEvent extends Event {
    private final PlayerEntity entity;

    public TravelEvent(Stage stage, PlayerEntity entity) {
        super(stage);
        this.entity = entity;
    }

    public PlayerEntity getEntity() {
        return entity;
    }
}
