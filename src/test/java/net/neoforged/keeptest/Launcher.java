package net.neoforged.keeptest;

/** Stands for the launcher at the bottom of the client's thread, with only the game above it. */
public final class Launcher implements Runnable {
    public volatile boolean foreign;

    @Override
    public void run() {
        foreign = net.minecraft.keeptest.Wrapper.ask();
    }
}
