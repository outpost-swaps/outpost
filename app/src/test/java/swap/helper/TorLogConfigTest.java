package swap.helper;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.LinkedHashMap;

import static org.junit.Assert.*;

public class TorLogConfigTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void theNoticeLogGoesInTheTorFolderWithAddressesScrubbed() {
        File torDir = new File("/tmp/a/Library/Application Support/outpost-swaps/tor-v13.0.6");
        LinkedHashMap<String, String> settings = TorLogConfig.overrides(torDir);
        assertEquals("notice file /tmp/a/Library/Application Support/outpost-swaps/tor-v13.0.6/tor-notice.log",
                settings.get("Log"));
        assertEquals("1", settings.get("SafeLogging"));
    }

    /** Tor does not strip quotes on a Log line: a quoted path made it exit at start (2026-11-27). */
    @Test
    public void thePathIsNeverQuotedOrEscaped() {
        File torDir = new File("/tmp/a b/tor dir");
        String log = TorLogConfig.overrides(torDir).get("Log");
        assertFalse(log, log.contains("\""));
        assertTrue(log, log.endsWith(new File(torDir, TorLogConfig.FILE_NAME).getAbsolutePath()));
    }

    @Test
    public void anOversizedLogIsMovedAsideAndASmallOneIsKept() throws Exception {
        File torDir = folder.getRoot();
        File log = new File(torDir, TorLogConfig.FILE_NAME);
        Files.write(log.toPath(), new byte[10]);
        TorLogConfig.rotate(torDir);
        assertTrue("a small log stays", log.exists());

        Files.write(log.toPath(), new byte[(int) TorLogConfig.ROTATE_BYTES + 1]);
        TorLogConfig.rotate(torDir);
        assertFalse(log.exists());
        assertEquals(TorLogConfig.ROTATE_BYTES + 1, new File(torDir, TorLogConfig.FILE_NAME + ".1").length());
    }
}
