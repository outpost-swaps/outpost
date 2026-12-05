package swap.gui.controller.pages;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertTrue;

/**
 * The swap panel shortens a txid to fit ("06dc470a…"); right-click must copy the whole value, not the
 * shortened text the field's own Copy would take. Checked on the source: loading SwapsController needs
 * the native engine.
 */
public class StatusDetailCopyTest {

    @Test
    public void rightClickCopiesTheFullValueNotTheShortenedOne() throws Exception {
        String source = Files.readString(Path.of("src/main/java/swap/gui/controller/pages/SwapsController.java"), StandardCharsets.UTF_8);
        int apply = source.indexOf("private void applySwapStatusDetail(");
        String body = source.substring(apply, source.indexOf("\n    }\n", apply));
        assertTrue(body.contains("swapStatusDetail.setContextMenu(full.isBlank() ? null : copyMenu(full))"));
        int menu = source.indexOf("private static javafx.scene.control.ContextMenu copyMenu(String full)");
        String copy = source.substring(menu, source.indexOf("\n    }\n", menu));
        assertTrue("the clipboard gets the full value", copy.contains("content.putString(full)"));
        assertTrue(source.contains("return isTxid(full) ? \"Copy transaction ID\" : \"Copy\";"));
    }
}
