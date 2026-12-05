package swap.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Every heartbeat counts time the same way: seconds under a minute, then minutes. */
public class HeartbeatTextTest {
    @Test
    public void elapsedReadsInSecondsThenMinutes() {
        assertEquals("30s", HeartbeatText.elapsed(30));
        assertEquals("1m", HeartbeatText.elapsed(60));
        assertEquals("1m 30s", HeartbeatText.elapsed(90));
        assertEquals("2m", HeartbeatText.elapsed(120));
    }

    @Test
    public void ticksGiveExactMultiplesOfThePeriod() {
        assertEquals(90, HeartbeatText.atTick(3, 30));
        assertEquals(240, HeartbeatText.atTick(2, 120));
    }

    @Test
    public void thePreparingAndResumingLinesUseMinutes() {
        assertEquals("Still preparing swap... 30s", HeartbeatText.preparingSwap(30));
        // the Tor note once, at the first minute, not in every line
        assertEquals("Still preparing swap... 1m (everything goes over Tor; slow connections can add a minute or two)",
                HeartbeatText.preparingSwap(60));
        assertEquals("Still preparing swap... 1m 30s", HeartbeatText.preparingSwap(90));
        assertEquals("Still resuming swap... 2m", HeartbeatText.resumingSwap(120));
        assertTrue(HeartbeatText.resumingSwap(60).startsWith("Still resuming swap... 1m (loading the wallets"));
    }
}
