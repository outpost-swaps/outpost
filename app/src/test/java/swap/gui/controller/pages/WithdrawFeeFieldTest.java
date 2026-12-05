package swap.gui.controller.pages;

import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.*;

/**
 * The Withdraw fee field must say what the highlighted fee button says. 2026-11-28: "99%" was relabelled to
 * 1 sat/vB after a refetch while the field kept 2, and the withdrawal (2819c55d) paid 2 sat/vB.
 */
public class WithdrawFeeFieldTest {

    @Test
    public void aSelectedEstimateFollowsItsNewRate() {
        // The field already says 2 from the first fetch; the refetch says 99% = 1.
        assertEquals("1", WithdrawController.feeFieldAfterEstimates("0.99", Map.of("0.99", 1, "0.5", 1, "0.1", 1)));
        assertEquals("3", WithdrawController.feeFieldAfterEstimates("0.5", Map.of("0.99", 5, "0.5", 3, "0.1", 1)));
    }

    @Test
    public void anEmptyFieldGetsTheDefault() {
        assertEquals("2", WithdrawController.feeFieldAfterEstimates("0.99", Map.of("0.99", 2)));
    }

    @Test
    public void aTypedFeeIsNeverOverwritten() {
        assertNull(WithdrawController.feeFieldAfterEstimates(null, Map.of("0.99", 1)));
    }

    @Test
    public void aMissingEstimateLeavesTheField() {
        assertNull(WithdrawController.feeFieldAfterEstimates("0.99", Map.of("0.5", 1)));
        assertNull(WithdrawController.feeFieldAfterEstimates("0.99", null));
    }

    @Test
    public void theWithdrawalOf2819c55dIsRefused() {
        // 99% highlighted and showing 1 sat, field holding 2: refused, and the warning names both rates.
        String warning = WithdrawController.feeMismatch("0.99", Map.of("0.99", 1, "0.5", 1, "0.1", 1), 2);
        assertNotNull(warning);
        assertTrue(warning, warning.contains("2 sat/vB") && warning.contains("99% estimate is 1 sat/vB"));
        assertTrue(WithdrawController.feeMismatch("0.1", Map.of("0.1", 4), 7).contains("10% estimate is 4"));
    }

    @Test
    public void matchingOrManualFeesPass() {
        assertNull(WithdrawController.feeMismatch("0.99", Map.of("0.99", 2), 2));
        assertNull(WithdrawController.feeMismatch("0.5", Map.of("0.5", 3), 3));
        assertNull(WithdrawController.feeMismatch(null, Map.of("0.99", 1), 25));   // manual: any rate
        assertNull(WithdrawController.feeMismatch("0.99", null, 2));               // estimates never loaded
    }
}
