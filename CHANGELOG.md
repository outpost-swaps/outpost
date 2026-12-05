# Changelog

Every change to Outpost, newest first. The release page for each version has the short summary.

## 0.1.1-beta

### New

#### Sellers table, redesigned

- **Sellers appear as they answer.** Each seller shows up the moment its quote arrives, so the first ones appear
  within seconds instead of after about a minute, and the line under the table counts them as they come in
  ("30 sellers · still checking…", then "30 sellers").
- **Onion sellers and onion rendezvous points are reachable.** A fixed 10-second limit inside the networking library
  made every onion connection fail; onion addresses now get 60 seconds.
- **One row per seller,** even when a seller is reachable at several addresses (its onion address when it has
  one).
- **Easier to read and compare:** cheapest first; the seller's name with a tag for how it is reached (onion, dns or ip) and its full
  address on hover; right-click copies the address or the name. Price comes first (8 decimals), then how far it is
  from the market price (green near it, amber above 5%), then Min, Max and Refund (amber below 100%). Every column is
  sized to fit its numbers, nothing is cut off, and the column titles explain themselves on hover.
- **Your own record with each seller:** a dot by the name shows how your swaps with that seller went (green, amber or
  red by how many completed; hollow grey when you tried and nothing got going). Hover for the counts and the last
  outcome.

#### Swapping
- **Confirm the seller's final offer before anything is locked.** When setup with a seller has finished, a window shows
  what you lock and its network fee, the Monero you receive, the price compared with when you started, the seller, and
  what a failed swap would refund. Nothing is locked until you choose **Lock BTC**. **Cancel swap**, or letting the 2
  minutes run out, leaves your deposit untouched for the next swap. The window opens whichever page you are on.
- **Stricter checks on what a seller offers,** both before anything is signed: an offer whose price got more than 2%
  worse since you started is refused, and so is a seller whose anti-spam deposit differs from the refund policy it
  advertised (for example, one listed with a 100% refund that then asks for a deposit).
- **Clearer when a seller can't be reached:** a seller that doesn't answer is asked again over a new connection, and the
  swap panel says "Couldn't reach the seller over Tor" instead of "Setup failed".
- **Right-click to copy** the full transaction ID shown while a swap runs.

#### History, rebuilt
- **Every swap shows what it agreed:** short swap ID (full ID on hover and Copy), date, BTC paid, XMR bought, price,
  status and seller. The seller's own sales (ASB History) show BTC received, XMR sold and price, and both tables line
  up column for column. Every column sorts.
- **Totals beside each chart:** total BTC, total XMR and the average price, each with how many swaps it covers.
  Your totals count only finished buys: a refunded, cancelled or unfinished swap bought nothing, so its agreed
  amounts are shown dimmed, with a note on hover saying what happened, and are left out of the totals.
- **Click a seller** to see only your swaps with that seller; the chart and totals follow.
- Swaps made with 0.1.0 or earlier did not record some amounts; hovering a "-" says so.

#### Selling (ASB)
- Changing the Monero node, the Bitcoin server or the trading settings asks first when the seller has unfinished
  swaps, since the change restarts it.
- Quotes only offer amounts the seller can actually set up at current fees, so buyers no longer fail in setup when
  fees are high.

#### Top bar and Withdraw
- **A tidier top bar:** the page tabs fill the left half; the Tor, Dojo, seller and Whirlpool icons start above the
  right-hand card, with the Ashigaru Whirlpool swirl for Whirlpool. The XMR spot price keeps one size and lines up
  with the card below.
- **Withdraw amounts always show 8 decimals** (0.00000990, not 0.0000099), in the coin table and the confirm window.

### Fixed

- **Whirlpool start-up.** The wallet now gives Whirlpool the seed data it needs to set up its own wallet. With
  automatic mixing on, Whirlpool starts alongside the seller, and the log says when it is starting, connected,
  stopped, or could not start (swaps and the seller are not affected).
- **Privacy.**
  - The Dojo connection test and the Dojo list looked up the Dojo's host name with your system's DNS before handing the
    connection to Tor. Tor now resolves it.
  - The seller (ASB) could connect directly, outside Tor, to some kinds of address (a mistyped or unusual rendezvous
    address). With Tor on it now connects to nothing outside Tor except your own computer.
  - Each network (testnet, mainnet) now has its own seller onion address, so a profile used on both networks no longer
    shows the same address on both. An existing address is kept for the network you use it on.
  - A server on your own computer or home network is reached directly (Tor cannot reach it); everything else still
    goes through Tor only.
  - A new guard inside the app refuses to look up any host name outside your computer and home network, so a name can
    only reach Tor unresolved; any code that tries a local lookup is stopped and logged.
- **Recovery.**
  - If the seller published its Monero lock and stopped (crash, power loss) before saving that step, it could abandon
    the swap on restart and leave its Monero behind. It now resumes or refunds it.
  - A Bitcoin lock that the seller stopped waiting for is no longer published late.
  - The cancel timelock is checked again before the redeem signature is sent.
  - A swap you cancelled at the confirmation window, or that timed out there, is listed as aborted and is not resumed
    at the next start (it showed "Swap failed").
- **Speed and connections.**
  - **Failover is on by default for the app's public servers and nodes,** so a public Bitcoin server or Monero
    node that goes down mid-swap no longer stops the swap. **Your own server or node never fails over** to a
    public one: one marked as personal, or on your computer or home network, is always the only one used.
  - Your Bitcoin server and Monero node are checked every 10 minutes (not only at start) while no swap runs; the
    log says when one stops answering and when it is back, and a swap started while yours is down says so first.
  - A Bitcoin server that stops answering during the wallet sync is given up on after 30 seconds instead of 2.5
    minutes: Outpost reconnects, or moves to the next server when failover is on. Your own server is never swapped for
    another.
  - A seller that does not answer the quote request is asked again over a new connection (the log says so), and a
    failed start is retried after 10 seconds instead of 60.
  - A rendezvous point that was really a seller made every seller-list refresh wait 90 seconds; it is gone from the
    list.
  - A Tor left running by an earlier crash is stopped before Tor starts, instead of blocking it.
  - The Bitcoin server check in Settings now asks exactly what the wallet asks, so a server the wallet cannot use no
    longer passes it.
- **From Eigenwallet 5.0.5:** a confirmed cancel transaction counts as proof the cancel timelock expired; the block
  height is the highest one the Bitcoin servers report; the seller waits at least an hour between rendezvous
  re-registrations.
- **From Eigenwallet 5.0.6:** a seller's proposed fee rate for the cancel and refund transactions is accepted down to
  one quarter of your own estimate (it was half), so two fee estimators that disagree no longer fail a swap at setup.
  The upper limit (3x) is unchanged.
- **From Eigenwallet 5.1.0:** Bitcoin signatures received during swap setup must be in the low-S form (BIP 146).
  A seller could otherwise hand over a cancel signature that makes the cancel transaction non-standard, so nodes
  would not relay it and the refund would be blocked. Signatures are also converted to low-S before a transaction is
  published, and an empty signature in a published transaction is now an error instead of a crash.
- **Steadier swap start.** A quote asked while the connection to the seller was still opening failed at once and
  restarted the whole swap start; it now waits for the connection. The quote after your deposit is asked again
  over a new connection like the first one, and a Monero check node that cannot answer no longer holds the start
  for up to a minute once enough others have answered.
- **A seller that goes offline at the last step is explained.** The swap log says your Bitcoin is safe, names the
  Bitcoin block at which the automatic refund starts, counts the tries, and says when the seller is back.
- **A mined refund is always noticed.** A Bitcoin server that stopped answering could leave the app waiting for a
  confirmation that had already happened. Every status check now has a time limit and is retried, and a long wait
  says in the log what it sees every 10 minutes.
- **Clearer refund log:** the cancel and refund are each announced once, and the log no longer says the refund waits
  for the cancel to confirm (it follows right away).
- **Seller (ASB).**
  - A peer that keeps dropping the connection is no longer redialled every few seconds.
  - The log no longer says "You are not on the latest version" with a link to another project.
- **QR codes work again in the downloaded app.** In 0.1.0 the packaged app was missing a character-set module the QR
  library needs, so no QR code showed (not the deposit address during a swap, not the Liquidity page), and on the
  Liquidity page the failure also left the status, peer ID, limits and earnings empty. A release check now fails any
  package missing a module the app needs.
- **Lower Bitcoin lock fee.** The lock now pays your Dojo's next-block estimate (99% confidence), never less than
  the 500 sats every seller accepts. It used to take the higher of two estimates and add 25%, so it often paid one or
  two sat/vB more than needed.
- **A seller that goes offline after locking its Monero no longer sends the swap round in circles.** Outpost stays
  on the last step and keeps trying to reach the seller, says once (and then every 10 minutes) that the seller is
  offline and what happens next, and refunds your Bitcoin automatically if the seller never returns. It also no longer
  starts a new connection to the seller every 5 seconds over the one still opening, which kept the swap from ever
  reaching it.
- **macOS zip.** The zip is now packed without file metadata. With it, Finder's unzip could write extra files into
  the signed app, and macOS then called the app "damaged". The release build now fails if any such entry is left.
- **Withdraw fee.** In 0.1.0, switching the account to withdraw from refreshed the fee estimates and the labels on the
  99% / 50% / 10% buttons, but not the fee field, which kept the earlier rate. The withdrawal paid what the field
  said (the confirmation showed it), so it could pay more than the highlighted button. The field now always follows
  the highlighted button, and a withdrawal whose fee field and highlighted button disagree is refused before
  anything is signed. A fee you type yourself is never changed.
- **Smaller fixes:** the History charts keep their size and stay clear of the totals at any window size; the
  "Received ... XMR" line is green; the Withdraw button for ticked coins reads "Sweep (n)" and is no longer cut off; a Test connection result in Settings clears after a minute, so an old result never
  looks like a fresh one.

### Updated

- **Tor 0.4.9.17**, built from the Tor Project's signed Tor Expert Bundle (Tor Browser 16.0.3) and checked against its
  published checksums and signature. Windows now uses 64-bit Tor.
- Tor keeps its own notice log in the app's data folder (`tor-notice.log`, addresses scrubbed), so a connection
  problem can be diagnosed.

## 0.1.0-beta (2026-11-20)

First public beta.
