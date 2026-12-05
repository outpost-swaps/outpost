package swap.model;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.*;

public class AsbRestartWarningTest {

    @Test
    public void askOnlyWhenARunningAsbHasUnfinishedSwaps() {
        assertTrue(AsbRestartWarning.needed(true, 1));
        assertTrue(AsbRestartWarning.needed(true, 3));
        assertFalse("nothing to pause", AsbRestartWarning.needed(true, 0));
        assertFalse("a stopped ASB is not restarted", AsbRestartWarning.needed(false, 2));
    }

    @Test
    public void theWordingNamesTheChangeAndTheCount() {
        assertEquals("Changing the Monero node restarts the ASB. It has 1 unfinished swap.",
                AsbRestartWarning.summary(1, "the Monero node"));
        assertEquals("Changing the Electrum server restarts the ASB. It has 2 unfinished swaps.",
                AsbRestartWarning.summary(2, "the Electrum server"));
        String[] text = AsbRestartWarning.text(2);
        assertEquals(5, text.length);
        assertEquals("Keep current settings", text[3]);
        assertEquals("Change and restart", text[4]);
        assertTrue(text[2].contains("nothing works on them"));
        assertTrue(AsbRestartWarning.text(1)[2].contains("nothing works on it"));
    }

    /** All three Settings changes that restart the ASB ask first. */
    @Test
    public void everySettingsPathThatRestartsTheAsbAsksFirst() throws Exception {
        String source = Files.readString(
                Path.of("src/main/java/swap/gui/controller/pages/SettingsController.java"), StandardCharsets.UTF_8);
        assertTrue(source.contains("askThenApply(xmrNode, oldValue, \"the Monero node\", () -> setXmrNode(newValue))"));
        assertTrue(source.contains("askThenApply(electrumServer, oldValue, \"the Electrum server\", () -> setElectrumServer(newValue))"));
        int update = source.indexOf("public void onUpdateButtonClick()");
        int guard = source.indexOf("okToRestartAsb(\"the ASB trading settings\")", update);
        int work = source.indexOf("GUISwap.executorService.submit", update);
        assertTrue("Update asks before it saves and restarts", update > 0 && guard > update && guard < work);
        // Every restart of the ASB in Settings sits in one of the guarded paths.
        assertEquals(3, source.split("appAsb.restart\\(\\)", -1).length - 1);
    }
}
