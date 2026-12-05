package swap.gui;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertTrue;

/**
 * Every page's checker calls GUISwap.publishHiddenService while the onion is unpublished; it must publish
 * once (Tor rejected the 4 extras at every start). Checked on the source: the method needs a running Tor.
 */
public class HiddenServicePublishTest {

    @Test
    public void theOnionIsPublishedOnceWhateverTheNumberOfCallers() throws Exception {
        String source = Files.readString(Path.of("src/main/java/swap/gui/GUISwap.java"), StandardCharsets.UTF_8);
        int method = source.indexOf("public static synchronized void publishHiddenService()");
        assertTrue("one caller at a time", method > 0);
        int guard = source.indexOf("if (hiddenServiceContainer != null) {", method);
        int publish = source.indexOf("tor.publishHiddenService(", method);
        assertTrue("returns when already published, before publishing", guard > method && guard < publish);
        assertTrue("callers on other threads see the result",
                source.contains("public static volatile HsContainer hiddenServiceContainer"));
    }
}
