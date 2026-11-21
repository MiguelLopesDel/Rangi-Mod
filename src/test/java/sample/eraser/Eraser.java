package sample.eraser;

/** Stands for another mod's code reaching for something kept. */
public final class Eraser {
    public static boolean direct() {
        return io.github.miguellopesdel.rangi.keep.Keep.foreignCallerForTest("guarded.Thing");
    }

    public static boolean throughTheGame() {
        return net.minecraft.keeptest.Wrapper.ask();
    }

    public static boolean throughALambda() {
        java.util.function.BooleanSupplier s = () -> io.github.miguellopesdel.rangi.keep.Keep.foreignCallerForTest("guarded.Thing");
        return s.getAsBoolean();
    }

    public static boolean throughItsOwnOverride() {
        return io.github.miguellopesdel.rangi.keep.KeptBody.remove();
    }

    private Eraser() {
    }
}
