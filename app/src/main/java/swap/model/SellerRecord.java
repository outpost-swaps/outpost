package swap.model;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/**
 * How your own finished swaps with one seller went, from History: completed (XMR received), refunded
 * (your BTC came back) and punished (the BTC was lost). Safely aborted swaps (nothing locked) and swaps
 * still running do not count. Sellers are matched by peer id, so a seller that moved from an onion to a
 * domain keeps its record.
 */
public record SellerRecord(int completed, int refunded, int punished, String last, int aborted) {

    /** Green, amber or red by the share of finished swaps that completed (see {@link #mark()}). */
    public enum Mark { GOOD, REFUNDED, PUNISHED, NONE }

    public SellerRecord(int completed, int refunded, int punished) {
        this(completed, refunded, punished, "", 0);
    }

    public SellerRecord(int completed, int refunded, int punished, String last) {
        this(completed, refunded, punished, last, 0);
    }

    /** Green from this share of completed swaps up. */
    static final double GOOD_SHARE = 0.80;
    /** Amber from this share up; red below it. */
    static final double FAIR_SHARE = 0.50;

    /** The peer id in a multiaddr ("…/p2p/12D3KooW…"), or "" when it has none. */
    public static String peerId(String multiaddr) {
        if (multiaddr == null) {
            return "";
        }
        int at = multiaddr.lastIndexOf("/p2p/");
        if (at < 0) {
            return "";
        }
        String rest = multiaddr.substring(at + 5);
        int slash = rest.indexOf('/');
        return slash < 0 ? rest : rest.substring(0, slash);
    }

    /** Each seller's record by peer id, from the History swaps (only swaps whose seller is known count). */
    public static Map<String, SellerRecord> fromHistory(Collection<SwapData> swaps) {
        Map<String, int[]> counts = new HashMap<>();
        Map<String, Integer> aborted = new HashMap<>();
        Map<String, String[]> lastOutcome = new HashMap<>();
        for (SwapData swap : swaps) {
            String peer = peerId(swap.seller());
            if (peer.isEmpty() || swap.status() == null) {
                continue;
            }
            if ("SAFELY_ABORTED".equals(swap.status())) {
                aborted.merge(peer, 1, Integer::sum);
            }
            int index = switch (swap.status()) {
                case "XMR_REDEEMED" -> 0;
                case "REFUNDED", "PARTIALLY_REFUNDED" -> 1;
                case "PUNISHED" -> 2;
                default -> -1;
            };
            if (index >= 0) {
                counts.computeIfAbsent(peer, key -> new int[3])[index]++;
                // The most recent finished swap (dates are "yyyy-MM-dd HH:mm", so they compare as text).
                String date = swap.date() == null ? "" : swap.date();
                String[] latest = lastOutcome.get(peer);
                if (latest == null || date.compareTo(latest[0]) > 0) {
                    lastOutcome.put(peer, new String[] {date, new String[] {"completed", "refunded", "punished"}[index]});
                }
            }
        }
        Map<String, SellerRecord> records = new HashMap<>();
        counts.forEach((peer, c) -> records.put(peer, new SellerRecord(c[0], c[1], c[2], lastOutcome.get(peer)[1], aborted.getOrDefault(peer, 0))));
        // Sellers with only stopped swaps still get a record (a grey dot, and the count in the hover).
        aborted.forEach((peer, n) -> records.putIfAbsent(peer, new SellerRecord(0, 0, 0, "", n)));
        return records;
    }

    /** How soon a new attempt with the same seller must follow a failed one to count as its retry. */
    static final java.time.Duration RETRY_WINDOW = java.time.Duration.ofMinutes(10);

    /** One swap log's attempt: the seller asked for a quote, when, and when the log was last written. */
    record Attempt(String id, String seller, java.time.Instant asked, java.time.Instant lastWritten) {}

    /**
     * Swap starts that reached a seller (asked it for a quote) but never became a swap, from the per-swap
     * logs: each {@code swap-<id>.log} whose id is not in History, counted for the seller named in its
     * {@code V5_BOB_REQUESTING_QUOTE} line. Only the start of each log is read. An attempt followed within
     * {@link #RETRY_WINDOW} of its last log line by another attempt with the same seller is that start's
     * retry, not a failed start of its own: a start that failed once and then went through counts nothing,
     * and a run of failed retries counts once (mainnet 2026-12-04: swap 3e9771a2 failed to reach the seller,
     * the retry e399f3d0 completed, and the hover said "1 failed to start").
     */
    public static Map<String, Integer> failedStartsFromLogs(java.io.File logsDir, java.util.Set<String> historySwapIds) {
        Map<String, Integer> counts = new HashMap<>();
        java.io.File[] logs = logsDir == null ? null : logsDir.listFiles((dir, name) -> name.startsWith("swap-") && name.endsWith(".log"));
        if (logs == null) {
            return counts;
        }
        java.util.List<Attempt> attempts = new java.util.ArrayList<>();
        for (java.io.File log : logs) {
            Attempt attempt = readAttempt(log);
            if (attempt != null) {
                attempts.add(attempt);
            }
        }
        for (Attempt attempt : attempts) {
            if (historySwapIds.contains(attempt.id()) || retriedLater(attempt, attempts)) {
                continue;
            }
            counts.merge(attempt.seller(), 1, Integer::sum);
        }
        return counts;
    }

    static boolean retriedLater(Attempt failed, java.util.List<Attempt> attempts) {
        if (failed.asked() == null) {
            return false;
        }
        java.time.Instant end = failed.lastWritten() != null && failed.lastWritten().isAfter(failed.asked())
                ? failed.lastWritten() : failed.asked();
        java.time.Instant deadline = end.plus(RETRY_WINDOW);
        for (Attempt other : attempts) {
            if (other != failed && other.seller().equals(failed.seller()) && other.asked() != null
                    && other.asked().isAfter(failed.asked()) && !other.asked().isAfter(deadline)) {
                return true;
            }
        }
        return false;
    }

    /** The log's quote request (seller and time), or null when it has none or cannot be read. */
    static Attempt readAttempt(java.io.File log) {
        String id = log.getName().substring(5, log.getName().length() - 4);
        try (java.io.BufferedReader reader = java.nio.file.Files.newBufferedReader(log.toPath(), java.nio.charset.StandardCharsets.UTF_8)) {
            String line;
            for (int read = 0; read < 400 && (line = reader.readLine()) != null; read++) {
                if (!line.contains("V5_BOB_REQUESTING_QUOTE")) {
                    continue;
                }
                org.json.JSONObject json = new org.json.JSONObject(line);
                org.json.JSONObject fields = json.optJSONObject("fields");
                String seller = fields == null ? "" : fields.optString("seller", "");
                if (seller.isEmpty()) {
                    return null;
                }
                java.time.Instant asked = null;
                try {
                    asked = java.time.Instant.parse(json.optString("timestamp", ""));
                } catch (java.time.format.DateTimeParseException ignored) {
                    // No time: the attempt still counts, it just cannot be matched to a retry.
                }
                java.time.Instant lastWritten = log.lastModified() > 0 ? java.time.Instant.ofEpochMilli(log.lastModified()) : null;
                return new Attempt(id, seller, asked, lastWritten);
            }
        } catch (Exception ignored) {
            // An unreadable or malformed log is simply not counted.
        }
        return null;
    }

    /** Adds failed starts (by peer id) to the records: as stopped attempts, giving a grey dot when nothing finished. */
    public static Map<String, SellerRecord> withFailedStarts(Map<String, SellerRecord> records, Map<String, Integer> failedStarts) {
        Map<String, SellerRecord> merged = new HashMap<>(records);
        failedStarts.forEach((peer, n) -> merged.merge(peer, new SellerRecord(0, 0, 0, "", n),
                (a, b) -> new SellerRecord(a.completed(), a.refunded(), a.punished(), a.last(), a.aborted() + b.aborted())));
        return merged;
    }

    /**
     * The dot, by the share of finished swaps that completed: green from 80%, amber from 50%, red below;
     * {@link Mark#NONE} (grey) when nothing has finished. One bad swap does not outweigh a long good record (a punished swap
     * usually means the buyer's side missed its refund window, not that the seller misbehaved).
     */
    public Mark mark() {
        int finished = completed + refunded + punished;
        if (finished == 0) {
            return Mark.NONE;
        }
        double share = completed / (double) finished;
        if (share >= GOOD_SHARE) {
            return Mark.GOOD;
        }
        return share >= FAIR_SHARE ? Mark.REFUNDED : Mark.PUNISHED;
    }

    /**
     * The hover's history line as coloured parts, e.g. "30 completed" (green) · "5 refunded" (amber) ·
     * "3 punished" (red) · "6 failed to start" (grey) · "last: completed" (grey). Only non-zero counts.
     * Each part is {text, colour}.
     */
    public java.util.List<String[]> parts() {
        java.util.List<String[]> parts = new java.util.ArrayList<>();
        if (completed > 0) parts.add(new String[] {completed + " completed", "#7fc98f"});
        if (refunded > 0) parts.add(new String[] {refunded + " refunded", "#e0a44a"});
        if (punished > 0) parts.add(new String[] {punished + " punished", "#c0201a"});
        if (aborted > 0) parts.add(new String[] {aborted + " failed to start", "#9aa0a6"});
        if (last != null && !last.isEmpty()) parts.add(new String[] {"last: " + last, "#9aa0a6"});
        return parts;
    }

    /** The parts as plain text, joined with " · ". */
    public String describe() {
        return String.join(" · ", parts().stream().map(part -> part[0]).toList());
    }
}
