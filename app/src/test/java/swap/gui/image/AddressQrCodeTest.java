package swap.gui.image;

import static org.junit.Assert.assertTrue;

import java.nio.charset.Charset;
import org.junit.Test;

public class AddressQrCodeTest {
    /** The QR library loads Shift-JIS on first use; a runtime without jdk.charsets fails every QR code. */
    @Test
    public void theRuntimeHasTheCharsetTheQrLibraryNeeds() {
        assertTrue("SJIS must be supported (module jdk.charsets)", Charset.isSupported("SJIS"));
    }

    @Test
    public void aQrCodeIsEncoded() throws Exception {
        com.google.zxing.common.BitMatrix matrix = new com.google.zxing.MultiFormatWriter().encode(
                "monero:52UNVo7pSBD6LfxYcwSJpr2Be6nsVpWBxYZzaz1SH4H9AHcUAuPrWv", com.google.zxing.BarcodeFormat.QR_CODE, 200, 200);
        assertTrue(matrix.getWidth() > 0);
    }
}
