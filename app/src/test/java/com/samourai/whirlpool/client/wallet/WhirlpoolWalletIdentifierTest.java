package com.samourai.whirlpool.client.wallet;

import org.bitcoinj.params.TestNet3Params;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/**
 * Whirlpool's wallet id is computed from the HD_Wallet seed bytes as soon as a WhirlpoolWallet is built. This
 * test sits in Whirlpool's package to call that exact step with the wallet Outpost builds.
 */
public class WhirlpoolWalletIdentifierTest {

    private static final List<String> TEST_MNEMONIC = List.of(
            "abandon", "abandon", "abandon", "abandon", "abandon", "abandon",
            "abandon", "abandon", "abandon", "abandon", "abandon", "about");

    @Test
    public void theWalletIdOfOutpostsWalletCanBeComputed() {
        com.samourai.wallet.hd.HD_Wallet hd = new swap.wallet.SwapsWallet(
                TEST_MNEMONIC, "", TestNet3Params.get(), null, null).getHdWallet();
        String id = WhirlpoolWallet.computeWalletIdentifier(hd.getSeed(), hd.getPassphrase(), hd.getParams());
        assertNotNull(id);
        assertEquals(64, id.length());
    }

    @Test(expected = NullPointerException.class)
    public void withoutTheSeedBytesItFailsAsMixingDid() {
        WhirlpoolWallet.computeWalletIdentifier(null, "", TestNet3Params.get());
    }
}
