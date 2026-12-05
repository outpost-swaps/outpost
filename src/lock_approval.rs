//! The last confirmation before the buyer commits to locking Bitcoin.
//!
//! After setup the seller's final offer is known (how much Monero for how much Bitcoin, its
//! deposit, what a cancelled swap returns) but nothing is committed, signed or locked yet. The
//! engine shows these to the user and waits for an answer for at most
//! [`APPROVAL_TIMEOUT_SECS`]: the seller keeps the setup open for about three minutes, so a
//! longer wait would only end in a failed lock. Declined, expired or stopped: the swap ends
//! before the commit, nothing is spent and the deposit stays in the swap wallet.

use std::collections::HashMap;
use std::sync::{Mutex, OnceLock};
use std::time::{Duration, Instant};

use jni::objects::{JClass, JValue};
use jni::sys::{jboolean, jstring, JNI_TRUE};
use jni::JNIEnv;
use serde::Serialize;
use swap::util;
use tokio::sync::oneshot;

/// How long the confirmation stays open. Was 90 s like upstream's; 90 s felt rushed for reading the
/// offer (owner, 2026-11-24). Every seller keeps the setup open 180 s for the decision
/// (`SWAP_SETUP_DECISION_TIMEOUT`, ours and Eigenwallet 5.0.1 to 5.0.5), so 120 s still leaves a
/// minute for the commit (0.6 s in a testnet swap). Must stay well below 180.
pub(crate) const APPROVAL_TIMEOUT_SECS: u64 = 120;

const ON_LOCK_APPROVAL_REQUESTED_METHOD: &str = "onLockApprovalRequested";
const ON_LOCK_APPROVAL_REQUESTED_SIGNATURE: &str = "([B[B)V";

/// What the confirmation shows. All amounts are in satoshis or piconero.
#[derive(Clone, Debug, PartialEq, Eq, Serialize)]
#[serde(rename_all = "camelCase")]
pub(crate) struct LockDetails {
    pub seller: String,
    /// What goes into the lock (the swap amount).
    pub btc_lock_sats: u64,
    /// The network fee of the lock transaction, paid on top.
    pub lock_fee_sats: u64,
    /// The lock transaction's size in vbytes, so the window can show the fee rate (0 if unknown).
    pub lock_vsize: u64,
    /// What the seller will lock and the buyer receives (before the sweep fee).
    pub xmr_pico: u64,
    /// The price the swap started with, BTC per XMR, in satoshis.
    pub quoted_price_sats: u64,
    /// The price this offer works out to, BTC per XMR, in satoshis.
    pub offered_price_sats: u64,
    /// What a cancelled swap returns straight away (lock minus cancel and refund fees and
    /// any deposit the seller keeps).
    pub refund_if_cancelled_sats: u64,
    /// The seller's anti-spam deposit, kept from a refund (0 for most sellers).
    pub seller_deposit_sats: u64,
    pub timeout_secs: u64,
}

/// BTC per XMR (in satoshis) for `lock_sats` paying for `xmr_pico`.
pub(crate) fn offered_price_sats(lock_sats: u64, xmr_pico: u64) -> u64 {
    if xmr_pico == 0 {
        return u64::MAX;
    }
    ((lock_sats as u128 * 1_000_000_000_000u128) / xmr_pico as u128).min(u64::MAX as u128) as u64
}

impl LockDetails {
    pub(crate) fn new(
        seller: &str,
        btc_lock_sats: u64,
        lock_fee_sats: u64,
        xmr_pico: u64,
        quoted_price_sats: u64,
        cancel_fee_sats: u64,
        refund_fee_sats: u64,
        seller_deposit_sats: u64,
    ) -> Self {
        Self {
            seller: seller.to_owned(),
            btc_lock_sats,
            lock_fee_sats,
            lock_vsize: 0,
            xmr_pico,
            quoted_price_sats,
            offered_price_sats: offered_price_sats(btc_lock_sats, xmr_pico),
            refund_if_cancelled_sats: btc_lock_sats
                .saturating_sub(cancel_fee_sats)
                .saturating_sub(refund_fee_sats)
                .saturating_sub(seller_deposit_sats),
            seller_deposit_sats,
            timeout_secs: APPROVAL_TIMEOUT_SECS,
        }
    }

    pub(crate) fn from_setup(
        seller: &str,
        state2: &swap::protocol_v5::machine::bob::State2,
        lock_fee_sats: u64,
        lock_vsize: u64,
        quoted_price_sats: u64,
    ) -> Self {
        let mut details = Self::new(
            seller,
            state2.tx_lock.lock_amount().to_sat(),
            lock_fee_sats,
            state2.xmr.as_pico(),
            quoted_price_sats,
            state2.tx_cancel_fee.to_sat(),
            state2.tx_refund_fee.to_sat(),
            state2.btc_amnesty_amount.map(|amount| amount.to_sat()).unwrap_or(0),
        );
        details.lock_vsize = lock_vsize;
        details
    }
}

/// How the confirmation ended.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) enum Approval {
    Approved,
    Declined,
    TimedOut,
    /// The user stopped the swap (Disconnect) while the confirmation was open.
    Stopped,
}

fn pending() -> &'static Mutex<HashMap<String, oneshot::Sender<bool>>> {
    static PENDING: OnceLock<Mutex<HashMap<String, oneshot::Sender<bool>>>> = OnceLock::new();
    PENDING.get_or_init(|| Mutex::new(HashMap::new()))
}

fn register(swap_id: &str) -> oneshot::Receiver<bool> {
    let (sender, receiver) = oneshot::channel();
    pending().lock().unwrap().insert(swap_id.to_owned(), sender);
    receiver
}

fn forget(swap_id: &str) {
    pending().lock().unwrap().remove(swap_id);
}

/// Delivers the user's answer. Returns false when no confirmation for this swap is waiting
/// (it already ended, for example by timing out).
pub(crate) fn answer(swap_id: &str, approved: bool) -> bool {
    match pending().lock().unwrap().remove(swap_id) {
        Some(sender) => sender.send(approved).is_ok(),
        None => false,
    }
}

/// Waits for the answer, ending early when `still_running` turns false (checked every
/// `poll`). Anything but an explicit yes before the deadline is not an approval.
pub(crate) async fn wait_for_answer(
    mut receiver: oneshot::Receiver<bool>,
    timeout: Duration,
    poll: Duration,
    mut still_running: impl FnMut() -> bool,
) -> Approval {
    let deadline = Instant::now() + timeout;
    loop {
        let now = Instant::now();
        if now >= deadline {
            return Approval::TimedOut;
        }
        tokio::select! {
            answer = &mut receiver => {
                return match answer {
                    Ok(true) => Approval::Approved,
                    // An explicit no, or the request was dropped.
                    _ => Approval::Declined,
                };
            }
            _ = tokio::time::sleep(poll.min(deadline - now)) => {
                if !still_running() {
                    return Approval::Stopped;
                }
            }
        }
    }
}

/// Shows the confirmation in the app and waits for the answer.
pub(crate) async fn request(env: &JNIEnv<'_>, swap_id: &str, details: &LockDetails) -> Approval {
    let receiver = register(swap_id);
    let shown = (|| -> Option<()> {
        let json = serde_json::to_string(details).ok()?;
        let listener = util::get_swap_listener(env);
        let swap_id_bytes = env.byte_array_from_slice(swap_id.as_bytes()).ok()?;
        let json_bytes = env.byte_array_from_slice(json.as_bytes()).ok()?;
        if let JValue::Object(listener) = listener {
            env.call_method(
                listener,
                ON_LOCK_APPROVAL_REQUESTED_METHOD,
                ON_LOCK_APPROVAL_REQUESTED_SIGNATURE,
                &[JValue::from(swap_id_bytes), JValue::from(json_bytes)],
            )
            .ok()?;
            return Some(());
        }
        None
    })();
    if shown.is_none() {
        // Without a way to ask, never lock: the confirmation is required.
        forget(swap_id);
        tracing::warn!(%swap_id, "V5_BOB_LOCK_APPROVAL: the confirmation could not be shown, so nothing is locked");
        return Approval::Declined;
    }
    let approval = wait_for_answer(
        receiver,
        Duration::from_secs(APPROVAL_TIMEOUT_SECS),
        Duration::from_secs(1),
        || util::get_running_swap(env),
    )
    .await;
    forget(swap_id);
    tracing::info!(%swap_id, ?approval, "V5_BOB_LOCK_APPROVAL");
    approval
}

/// `ClientSwap.answerLockApproval(swapId, approved)`, called by the app when the user answers.
#[no_mangle]
pub extern "system" fn Java_swap_client_ClientSwap_answerLockApproval(
    env: JNIEnv,
    _class: JClass,
    swap_id: jstring,
    approved: jboolean,
) {
    if let Ok(swap_id) = util::get_string_value(&env, swap_id) {
        answer(&swap_id, approved == JNI_TRUE);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_offer_is_summarised_from_the_setup_amounts() {
        // 0.001 BTC locked for 0.25 XMR, seller deposit 2,000 sats, fees 300 + 400 sats.
        let details = LockDetails::new("seller", 100_000, 250, 250_000_000_000, 390_000, 300, 400, 2_000);
        assert_eq!(details.offered_price_sats, 400_000, "0.004 BTC per XMR");
        assert_eq!(details.refund_if_cancelled_sats, 100_000 - 300 - 400 - 2_000);
        assert_eq!(details.timeout_secs, 120);
        let json = serde_json::to_value(&details).unwrap();
        for key in ["seller", "btcLockSats", "lockFeeSats", "lockVsize", "xmrPico", "quotedPriceSats", "offeredPriceSats", "refundIfCancelledSats", "sellerDepositSats", "timeoutSecs"] {
            assert!(json.get(key).is_some(), "{} is sent to the app", key);
        }
    }

    #[test]
    fn odd_amounts_do_not_overflow_or_go_negative() {
        assert_eq!(offered_price_sats(1, 0), u64::MAX);
        assert_eq!(LockDetails::new("s", 500, 0, 1, 0, 400, 400, 0).refund_if_cancelled_sats, 0);
    }

    #[tokio::test]
    async fn yes_approves_and_no_declines() {
        for (said, expected) in [(true, Approval::Approved), (false, Approval::Declined)] {
            let receiver = register("swap-yes-no");
            assert!(answer("swap-yes-no", said));
            let got = wait_for_answer(receiver, Duration::from_secs(5), Duration::from_millis(10), || true).await;
            assert_eq!(got, expected);
        }
    }

    #[tokio::test]
    async fn no_answer_in_time_is_not_an_approval() {
        let receiver = register("swap-timeout");
        let got = wait_for_answer(receiver, Duration::from_millis(50), Duration::from_millis(10), || true).await;
        assert_eq!(got, Approval::TimedOut);
        forget("swap-timeout");
        assert!(!answer("swap-timeout", true), "a late yes reaches nobody");
    }

    #[tokio::test]
    async fn stopping_the_swap_ends_the_wait() {
        let receiver = register("swap-stopped");
        let got = wait_for_answer(receiver, Duration::from_secs(5), Duration::from_millis(10), || false).await;
        assert_eq!(got, Approval::Stopped);
        forget("swap-stopped");
    }

    #[tokio::test]
    async fn a_dropped_request_is_not_an_approval() {
        let receiver = register("swap-dropped");
        forget("swap-dropped");
        let got = wait_for_answer(receiver, Duration::from_secs(5), Duration::from_millis(10), || true).await;
        assert_eq!(got, Approval::Declined);
    }

    #[test]
    fn the_buy_path_asks_before_the_commit() {
        let buy = include_str!("buy_xmr_v5.rs");
        let ask = buy.find("lock_approval::request(").expect("the buy path asks for the confirmation");
        let commit = buy.find("handle.commit()").expect("the buy path commits");
        let setup = buy.find(".start_swap(").expect("the buy path runs setup");
        assert!(setup < ask && ask < commit, "the confirmation sits between setup and the commit");
    }

    /// The buyer's window must close well before sellers give up on the setup (180 s), or an
    /// approval near the end would fail the commit.
    #[test]
    fn the_window_closes_well_before_the_seller_gives_up() {
        let seller_decision_timeout = swap::protocol_v5::p2p::defaults::SWAP_SETUP_DECISION_TIMEOUT.as_secs();
        assert_eq!(seller_decision_timeout, 180);
        assert!(APPROVAL_TIMEOUT_SECS + 45 <= seller_decision_timeout);
    }

}
