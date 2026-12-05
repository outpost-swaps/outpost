package swap.gui.node;

import org.junit.Test;
import swap.model.Seller;

import java.util.List;

import static org.junit.Assert.*;

public class SellerTableColumnsTest {

    @Test
    public void widthSamplesCoverEveryDigit() {
        List<String> samples = List.of(SellerTableColumns.widest("0.0ddddddd"));
        assertEquals(10, samples.size());
        assertTrue(samples.contains("0.06666666"));   // cut to "0.006666..." when measured from "0.00814700"
        assertTrue(samples.contains("0.08888888"));
        assertEquals(List.of("<0.0001", "00.0000"), List.of(SellerTableColumns.widest("<0.0001", "dd.dddd")).subList(0, 2));
    }

    @Test
    public void sellersAreShownCheapestFirst() {
        // The order seen on 2026-11-30, unsorted as the answers arrived.
        List<Seller> arrived = List.of(
                seller("/onion3/z36mqhf3tvfbh2ap:9939", 0.00661318),
                seller("/dns4/swap.example/tcp/9939", 0.00661463),
                seller("/dns4/smvxa.example/tcp/9939", 0.00734000),
                seller("/onion3/kjbdwt7dvtbkj2vm:9939", 0.00686840),
                seller("/onion3/27fjo3av4xq2ljra:9939", 0.00666666));
        List<Double> prices = SellerTableColumns.cheapestFirst(arrived).stream().map(Seller::price).toList();
        assertEquals(List.of(0.00661318, 0.00661463, 0.00666666, 0.00686840, 0.00734000), prices);
    }

    private static Seller seller(String address, double price) {
        return new Seller(address, 0.001, 1.0, price, "100%");
    }
}
