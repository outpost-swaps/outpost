package swap.gui.controller.pages;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class SellerSearchingTextTest {
    @Test
    public void countsSellersNotServers() {
        assertEquals("Looking for sellers…", SellerListMerge.searchingText(0));
        assertEquals("1 seller · still checking…", SellerListMerge.searchingText(1));
        assertEquals("29 sellers · still checking…", SellerListMerge.searchingText(29));
    }

    @Test
    public void theCountStaysAfterTheRefresh() {
        assertEquals("No sellers found", SellerListMerge.foundText(0));
        assertEquals("1 seller", SellerListMerge.foundText(1));
        assertEquals("29 sellers", SellerListMerge.foundText(29));
    }
}
