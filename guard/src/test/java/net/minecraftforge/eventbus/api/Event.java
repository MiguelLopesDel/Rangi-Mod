package net.minecraftforge.eventbus.api;

/** Test stand-in for the loader's event. */
public class Event {
    public boolean canceled;

    public void setCanceled(boolean c) {
        canceled = c;
    }
}
