package swap.listener.impl;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import swap.model.LogType;

public class EngineLineTypeTest {
    @Test
    public void anOfflineSellerIsAWarning() {
        assertEquals(LogType.WARN, SwapListenerImpl.engineLineType(
                "The seller is not reachable right now, so your signature can't be delivered yet."));
        assertEquals(LogType.WARN, SwapListenerImpl.engineLineType(
                "Still waiting for the seller to come back online."));
        assertEquals(LogType.INFO, SwapListenerImpl.engineLineType("Monero lock transaction confirmations: 3/10"));
        assertEquals(LogType.INFO, SwapListenerImpl.engineLineType(null));
    }
}
