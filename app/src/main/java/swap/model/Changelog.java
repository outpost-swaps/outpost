package swap.model;

public class Changelog {
    public static final String TEXT =
        "- Sellers table redesigned: sellers appear as they answer, with price against the market and refund share at a glance, and a dot shows your own record with each\n" +
        "- Confirm the seller's final offer before any Bitcoin is locked\n" +
        "- Stricter checks: a much worse price, or a deposit the seller didn't advertise, is refused before anything is signed\n" +
        "- History rebuilt: each swap's seller, amounts and price, with totals; click a seller to see only those swaps\n" +
        "- Your own Electrum server or Monero node can now be on your home network or this computer\n" +
        "- Safer recovery if the seller stops mid-swap, faster recovery from servers or sellers that stop answering, and a clean start after a crash\n" +
        "- If a seller goes offline at the last step, the swap waits for it and shows how many blocks until the automatic refund\n" +
        "- Many smaller fixes and refinements across the app\n" +
        "- Tor 0.4.9.17\n" +
        "\n" +
        "Confused about the status of a swap? Just leave the swap client or ASB running, if over half a day has passed and you're still confused, contact the developers.";
}
