package swap.listener.impl;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.*;

/**
 * The lock confirmation must open whichever page is on screen (2026-11-27: on the Withdraw page the
 * Swaps page's button had no scene, the window crashed before opening and the engine waited 120 s for
 * nothing), and a window that cannot open must answer "no" at once. Checked on the source: showing it
 * needs a running JavaFX stage.
 */
public class LockApprovalWindowTest {

    private static String source() throws Exception {
        return Files.readString(Path.of("src/main/java/swap/listener/impl/SwapListenerImpl.java"), StandardCharsets.UTF_8);
    }

    private static String method(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue(signature, start > 0);
        return source.substring(start, source.indexOf("\n    }\n", start));
    }

    @Test
    public void theLockConfirmationDoesNotNeedTheSwapsPageOnScreen() throws Exception {
        String body = method(source(), "public void onLockApprovalRequested(");
        assertFalse("no direct lookup through the Swaps page's scene", body.contains("getScene().getWindow()"));
        assertTrue(body.contains("appWindow(swapsController.cancelButton)"));
    }

    @Test
    public void aWindowThatCannotOpenAnswersNoAtOnce() throws Exception {
        String body = method(source(), "public void onLockApprovalRequested(");
        int show = body.indexOf("PopupConfirmLock.show(");
        int fallback = body.indexOf("catch (RuntimeException e)");
        assertTrue(show > 0 && fallback > show);
        assertTrue(body.substring(fallback).contains("answerLockApproval(swapId, false)"));
    }

    @Test
    public void appWindowCopesWithANodeThatIsNotOnScreen() throws Exception {
        String body = method(source(), "static javafx.stage.Stage appWindow(");
        assertTrue(body.contains("scene != null"));
        assertTrue(body.contains(".orElse(null)"));
        assertFalse(method(source(), "private void offerSellerFeeRetry(").contains("getScene().getWindow()"));
    }
}
