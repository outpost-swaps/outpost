package swap.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.Test;

public class SellerRecordTest {
    private static final String ONION = "/onion3/abcdef:9939/p2p/12D3KooWAAA";
    private static final String SAME_PEER_DNS = "/dns4/maker.example/tcp/9939/p2p/12D3KooWAAA";
    private static final String OTHER = "/dns4/other.example/tcp/9939/p2p/12D3KooWBBB";

    private static SwapData swap(String status, String seller) {
        return new SwapData("id-" + status + seller.hashCode(), status, "2026-11-23 10:00", seller);
    }

    @Test
    public void readsThePeerId() {
        assertEquals("12D3KooWAAA", SellerRecord.peerId(ONION));
        assertEquals("12D3KooWAAA", SellerRecord.peerId("/p2p/12D3KooWAAA"));
        assertEquals("", SellerRecord.peerId("/dns4/x/tcp/1"));
        assertEquals("", SellerRecord.peerId(null));
    }

    @Test
    public void countsOnlyFinishedSwapsAndMatchesByPeer() {
        Map<String, SellerRecord> records = SellerRecord.fromHistory(List.of(
                swap("XMR_REDEEMED", ONION), swap("XMR_REDEEMED", SAME_PEER_DNS), swap("REFUNDED", ONION),
                swap("SAFELY_ABORTED", ONION), swap("BTC_LOCKED", ONION), swap("PUNISHED", OTHER),
                new SwapData("no-seller", "XMR_REDEEMED", "", "")));
        SellerRecord a = records.get("12D3KooWAAA");
        assertEquals(2, a.completed());
        assertEquals(1, a.refunded());
        assertEquals(0, a.punished());
        assertEquals(1, records.get("12D3KooWBBB").punished());
        assertEquals(1, a.aborted());
        assertEquals(2, records.size());
        SellerRecord onlyStopped = SellerRecord.fromHistory(List.of(swap("SAFELY_ABORTED", OTHER))).get("12D3KooWBBB");
        assertEquals(SellerRecord.Mark.NONE, onlyStopped.mark());
        assertEquals("1 failed to start", onlyStopped.describe());
        assertEquals("#9aa0a6", onlyStopped.parts().get(0)[1]);
    }

    @Test
    public void theShareOfCompletedSwapsSetsTheDot() {
        assertEquals(SellerRecord.Mark.GOOD, new SellerRecord(5, 0, 0).mark());
        assertEquals(SellerRecord.Mark.GOOD, new SellerRecord(8, 1, 1).mark());      // 80%
        assertEquals(SellerRecord.Mark.REFUNDED, new SellerRecord(30, 5, 3).mark()); // 79%: amber, not red
        assertEquals(SellerRecord.Mark.REFUNDED, new SellerRecord(1, 1, 0).mark());  // 50%
        assertEquals(SellerRecord.Mark.PUNISHED, new SellerRecord(1, 1, 1).mark());  // 33%
        assertEquals(SellerRecord.Mark.PUNISHED, new SellerRecord(0, 1, 0).mark());
        assertEquals(SellerRecord.Mark.NONE, new SellerRecord(0, 0, 0).mark());
    }

    @Test
    public void theHoverNamesTheLastOutcome() {
        Map<String, SellerRecord> records = SellerRecord.fromHistory(List.of(
                new SwapData("a", "XMR_REDEEMED", "2026-11-13 20:20", ONION),
                new SwapData("b", "REFUNDED", "2026-11-14 04:10", ONION),
                new SwapData("c", "XMR_REDEEMED", "2026-11-11 09:00", ONION)));
        assertEquals("2 completed · 1 refunded · last: refunded", records.get("12D3KooWAAA").describe());
    }

    @Test
    public void theHoverSaysOnlyWhatHappened() {
        assertEquals("12 completed · 1 refunded", new SellerRecord(12, 1, 0).describe());
        assertEquals("1 punished", new SellerRecord(0, 0, 1).describe());
        assertTrue(new SellerRecord(3, 0, 0).describe().endsWith("3 completed"));
    }

    @Test
    public void failedStartsAreCountedFromLogsNotInHistory() throws Exception {
        java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("swap-logs");
        String quote = "{\"fields\":{\"message\":\"V5_BOB_REQUESTING_QUOTE\",\"swap_id\":\"x\",\"seller\":\"12D3KooWBBB\"}}";
        java.nio.file.Files.writeString(dir.resolve("swap-aaa.log"), "{\"fields\":{\"message\":\"Logging initialized\"}}\n" + quote + "\n");
        java.nio.file.Files.writeString(dir.resolve("swap-bbb.log"), quote + "\n");               // in History: not a failed start
        java.nio.file.Files.writeString(dir.resolve("swap-ccc.log"), "{\"fields\":{\"message\":\"Connecting\"}}\n"); // never asked
        java.nio.file.Files.writeString(dir.resolve("asb.log"), quote + "\n");                      // not a swap log
        Map<String, Integer> failed = SellerRecord.failedStartsFromLogs(dir.toFile(), java.util.Set.of("bbb"));
        assertEquals(Map.of("12D3KooWBBB", 1), failed);
        Map<String, SellerRecord> merged = SellerRecord.withFailedStarts(
                Map.of("12D3KooWAAA", new SellerRecord(3, 0, 0)), Map.of("12D3KooWAAA", 2, "12D3KooWBBB", 1));
        assertEquals(SellerRecord.Mark.GOOD, merged.get("12D3KooWAAA").mark());
        assertEquals(2, merged.get("12D3KooWAAA").aborted());
        assertEquals(SellerRecord.Mark.NONE, merged.get("12D3KooWBBB").mark());
    }

    private static java.nio.file.Path attemptLog(java.nio.file.Path dir, String id, String seller, String askedUtc, String lastWrittenUtc) throws Exception {
        java.nio.file.Path log = dir.resolve("swap-" + id + ".log");
        java.nio.file.Files.writeString(log, "{\"timestamp\":\"" + askedUtc + "\",\"level\":\"INFO\",\"fields\":{\"message\":\"V5_BOB_REQUESTING_QUOTE\",\"swap_id\":\""
                + id + "\",\"seller\":\"" + seller + "\"}}\n");
        java.nio.file.Files.setLastModifiedTime(log, java.nio.file.attribute.FileTime.from(java.time.Instant.parse(lastWrittenUtc)));
        return log;
    }

    /** Mainnet 2026-12-04: 3e9771a2 could not reach the seller, its retry e399f3d0 went through. */
    @Test
    public void aStartThatWentThroughOnRetryIsNotAFailedStart() throws Exception {
        java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("swap-logs");
        attemptLog(dir, "3e9771a2", "12D3KooWQQQ", "2026-12-04T20:12:09.373Z", "2026-12-04T20:14:18.195Z");
        attemptLog(dir, "e399f3d0", "12D3KooWQQQ", "2026-12-04T20:15:43.268Z", "2026-12-04T20:40:00Z");
        assertEquals(Map.of(), SellerRecord.failedStartsFromLogs(dir.toFile(), java.util.Set.of("e399f3d0")));
    }

    @Test
    public void failedRetriesCountAsOneStartAndOtherStartsStillCount() throws Exception {
        java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("swap-logs");
        // Two failed attempts in a row: one failed start.
        attemptLog(dir, "r1", "12D3KooWQQQ", "2026-12-04T10:00:00Z", "2026-12-04T10:02:00Z");
        attemptLog(dir, "r2", "12D3KooWQQQ", "2026-12-04T10:03:00Z", "2026-12-04T10:05:00Z");
        // A failed start long before, with nothing after it for 10 minutes: its own failed start.
        attemptLog(dir, "old", "12D3KooWQQQ", "2026-12-04T08:00:00Z", "2026-12-04T08:05:00Z");
        // Another seller's attempt right after does not make r2 a retry.
        attemptLog(dir, "other", "12D3KooWZZZ", "2026-12-04T10:06:00Z", "2026-12-04T10:30:00Z");
        assertEquals(Map.of("12D3KooWQQQ", 2), SellerRecord.failedStartsFromLogs(dir.toFile(), java.util.Set.of("other")));
    }
}
