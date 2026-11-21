package io.github.miguellopesdel.rangi.keep;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KeepForeignTest {
    @Test
    void anotherModAskingIsForeign() {
        assertTrue(sample.eraser.Eraser.direct());
    }

    @Test
    void anotherModGoingThroughTheGameIsStillForeign() {
        assertTrue(sample.eraser.Eraser.throughTheGame());
    }

    @Test
    void anotherModsLambdaIsForeign() {
        assertTrue(sample.eraser.Eraser.throughALambda());
    }

    @Test
    void anotherModGoingThroughItsOwnOverrideIsStillForeign() {
        assertTrue(sample.eraser.Eraser.throughItsOwnOverride());
    }

    @Test
    void thisModGoingThroughItsOwnOverrideIsNot() {
        assertFalse(KeptBody.remove());
    }

    @Test
    void theGameAloneOverTheLauncherIsNot() throws InterruptedException {
        net.neoforged.keeptest.Launcher launcher = new net.neoforged.keeptest.Launcher();
        Thread thread = new Thread(launcher);
        thread.start();
        thread.join();
        assertFalse(launcher.foreign);
    }

    @Test
    void thisModAskingIsNot() {
        assertFalse(Keep.foreignCallerForTest("guarded.Thing"));
    }
}
