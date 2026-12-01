package org.wwss.addon.events;

/** Base event used by the extracted movement hooks. */
public class Event {
    private final Stage stage;
    private boolean cancelled;

    public Event(Stage stage) {
        this.stage = stage;
    }

    public void cancel() {
        cancelled = true;
    }

    public void setCancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    public Stage getStage() {
        return stage;
    }

    public boolean isPost() {
        return stage == Stage.Post;
    }

    public boolean isPre() {
        return stage == Stage.Pre;
    }

    public enum Stage {
        Pre,
        Post
    }
}
