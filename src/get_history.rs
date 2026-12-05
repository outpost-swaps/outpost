use jni::objects::JClass;
use jni::sys::jstring;
use jni::JNIEnv;
use swap::database::StateCipher;
use swap::protocol::bob::BobState;
use swap::protocol::{Database, State};
use swap::{fs, util};

use crate::model::get_history_request::GetHistoryRequest;
use crate::model::get_history_response::GetHistoryResponse;
use crate::model::swap_data::SwapData;

#[tokio::main]
#[no_mangle]
#[warn(unused_variables)]
pub async extern "system" fn Java_swap_lib_AppSwap_getHistory(
    env: JNIEnv,
    _class: JClass,
    get_history_request_json: jstring,
) -> jstring {
    let get_history_request_json_string =
        match util::get_string_value(&env, get_history_request_json) {
            Ok(value) => value,
            Err(error) => {
                tracing::error!(?error, "Failed to read history request");
                return empty_history(&env);
            }
        };
    let get_history_request: GetHistoryRequest =
        match serde_json::from_str(get_history_request_json_string.as_str()) {
            Ok(value) => value,
            Err(error) => {
                tracing::error!(?error, "Failed to parse history request");
                return empty_history(&env);
            }
        };
    let cipher = match get_history_request.seed_base64.as_deref() {
        Some(encoded) => match crate::util::decode_seed(encoded) {
            Ok(seed) => Some(StateCipher::from_seed(&seed)),
            Err(error) => {
                tracing::error!(?error, "Invalid seed supplied for history decryption");
                return empty_history(&env);
            }
        },
        None => None,
    };

    let data_dir = match fs::system_data_dir() {
        Ok(value) => value,
        Err(error) => {
            tracing::error!(?error, "Failed to resolve data directory for history");
            return empty_history(&env);
        }
    };
    let db = match swap::database::SqliteDatabase::open_with_cipher(
        data_dir.join("sqlite"),
        cipher,
    )
    .await
    {
        Ok(value) => value,
        Err(error) => {
            tracing::error!(?error, "Failed to open history database");
            return empty_history(&env);
        }
    };

    let swaps = match db.all_with_dates().await {
        Ok(value) => value,
        Err(error) => {
            tracing::error!(?error, "Failed to read history from database");
            return empty_history(&env);
        }
    };

    // Resolve each swap's seller multiaddr independently: one orphan/partial row
    // (e.g. a crash between peer and state writes) must not panic the whole
    // history call, which would hide every other swap from auto-resume.
    for (swap_id, _state, _date) in &swaps {
        if let Err(error) = db.get_peer_id(*swap_id).await {
            tracing::warn!(swap_id = %swap_id, %error, "Skipping swap with missing peer record in history");
            continue;
        }
        // Peer record exists; addresses are resolved by resume/auto-resume paths.
    }
    #[allow(unused_mut)]
    let mut swaps_final: Vec<SwapData> = swaps
        .iter()
        .map(|(swap_id, state, date)| {
            match state {
                // A swap whose only persisted state is Started never locked
                // anything: report SAFELY_ABORTED so the GUI's auto-resume
                // filter skips it instead of re-running a doomed setup forever
                // (resuming re-runs setup from scratch, identical to a fresh
                // swap but holding the swap id hostage).
                State::Bob(BobState::Started {
                    btc_amount: _,
                    change_address: _,
                }) => SwapData {
                    swap_id: swap_id.to_string(),
                    status: "SAFELY_ABORTED".to_string(),
                    btc_lock_txid: None,
                    btc_refund_txid: None,
                    xmr_lock_txid: None,
                    xmr_redeem_txid: None,
                    date: date.clone(),
                },
                State::Bob(BobState::SwapSetupCompleted(_state2)) => SwapData {
                    swap_id: swap_id.to_string(),
                    status: "SETUP_COMPLETE".to_string(),
                    btc_lock_txid: None,
                    btc_refund_txid: None,
                    xmr_lock_txid: None,
                    xmr_redeem_txid: None,
                    date: date.clone(),
                },
                State::Bob(BobState::BtcLockSigned { state3, .. }) => SwapData {
                    swap_id: swap_id.to_string(),
                    status: "BTC_LOCK_SIGNED".to_string(),
                    btc_lock_txid: Option::from(state3.tx_lock_id().to_string()),
                    btc_refund_txid: None,
                    xmr_lock_txid: None,
                    xmr_redeem_txid: None,
                    date: date.clone(),
                },
                // Bob has locked Btc
                // Watch for Alice to Lock Xmr or for cancel timelock to elapse
                State::Bob(BobState::BtcLocked {
                    state3,
                    monero_wallet_restore_blockheight: _,
                }) => SwapData {
                    swap_id: swap_id.to_string(),
                    status: "BTC_LOCKED".to_string(),
                    btc_lock_txid: Option::from(state3.tx_lock_id().to_string()),
                    btc_refund_txid: None,
                    xmr_lock_txid: None,
                    xmr_redeem_txid: None,
                    date: date.clone(),
                },
                State::Bob(BobState::XmrLockProofReceived {
                    state,
                    lock_transfer_proof,
                    monero_wallet_restore_blockheight: _,
                }) => SwapData {
                    swap_id: swap_id.to_string(),
                    status: "XMR_LOCK_PROOF_RECEIVED".to_string(),
                    btc_lock_txid: Option::from(state.tx_lock_id().to_string()),
                    btc_refund_txid: None,
                    xmr_lock_txid: Option::from(lock_transfer_proof.tx_hash().0.to_string()),
                    xmr_redeem_txid: None,
                    date: date.clone(),
                },
                State::Bob(BobState::XmrLocked(state4)) => SwapData {
                    swap_id: swap_id.to_string(),
                    status: "XMR_LOCKED".to_string(),
                    btc_lock_txid: Option::from(state4.tx_lock.txid().to_string()),
                    btc_refund_txid: None,
                    xmr_lock_txid: None,
                    xmr_redeem_txid: None,
                    date: date.clone(),
                },
                State::Bob(BobState::EncSigSent(state)) => SwapData {
                    swap_id: swap_id.to_string(),
                    status: "ENC_SIG_SENT".to_string(),
                    btc_lock_txid: Option::from(state.tx_lock.txid().to_string()),
                    btc_refund_txid: None,
                    xmr_lock_txid: None,
                    xmr_redeem_txid: None,
                    date: date.clone(),
                },
                State::Bob(BobState::BtcRedeemed(_state5)) => SwapData {
                    swap_id: swap_id.to_string(),
                    status: "BTC_REDEEMED".to_string(),
                    btc_lock_txid: None,
                    btc_refund_txid: None,
                    xmr_lock_txid: None,
                    xmr_redeem_txid: None,
                    date: date.clone(),
                },
                State::Bob(BobState::CancelTimelockExpired(_state4)) => SwapData {
                    swap_id: swap_id.to_string(),
                    status: "CANCEL_TIMELOCK_EXPIRED".to_string(),
                    btc_lock_txid: None,
                    btc_refund_txid: None,
                    xmr_lock_txid: None,
                    xmr_redeem_txid: None,
                    date: date.clone(),
                },
                State::Bob(BobState::BtcCancelled(_state6)) => SwapData {
                    swap_id: swap_id.to_string(),
                    status: "CANCELLED".to_string(),
                    btc_lock_txid: None,
                    btc_refund_txid: None,
                    xmr_lock_txid: None,
                    xmr_redeem_txid: None,
                    date: date.clone(),
                },
                State::Bob(BobState::BtcRefunded(state6)) => {
                    // A stored state that fails to re-derive its refund transaction must not
                    // abort the batch; report the status without a refund txid instead.
                    let refund_txid = state6
                        .signed_refund_transaction()
                        .ok()
                        .map(|transaction| transaction.txid().to_string());
                    SwapData {
                        swap_id: swap_id.to_string(),
                        status: "REFUNDED".to_string(),
                        btc_lock_txid: None,
                        btc_refund_txid: refund_txid,
                        xmr_lock_txid: None,
                        xmr_redeem_txid: None,
                        date: date.clone(),
                    }
                }
                State::Bob(BobState::BtcPunished { tx_lock_id }) => SwapData {
                    swap_id: swap_id.to_string(),
                    status: "PUNISHED".to_string(),
                    btc_lock_txid: Option::from(tx_lock_id.to_string()),
                    btc_refund_txid: None,
                    xmr_lock_txid: None,
                    xmr_redeem_txid: None,
                    date: date.clone(),
                },
                State::Bob(BobState::SafelyAborted) => SwapData {
                    swap_id: swap_id.to_string(),
                    status: "SAFELY_ABORTED".to_string(),
                    btc_lock_txid: None,
                    btc_refund_txid: None,
                    xmr_lock_txid: None,
                    xmr_redeem_txid: None,
                    date: date.clone(),
                },
                State::Bob(BobState::XmrRedeemed { tx_lock_id }) => SwapData {
                    swap_id: swap_id.to_string(),
                    status: "XMR_REDEEMED".to_string(),
                    btc_lock_txid: Option::from(tx_lock_id.to_string()),
                    btc_refund_txid: None,
                    xmr_lock_txid: None,
                    xmr_redeem_txid: None,
                    date: date.clone(),
                },
                State::Alice(_) => SwapData {
                    swap_id: swap_id.to_string(),
                    status: "INVALID_STATE".to_string(),
                    btc_lock_txid: None,
                    btc_refund_txid: None,
                    xmr_lock_txid: None,
                    xmr_redeem_txid: None,
                    date: date.clone(),
                },
            }
        })
        .rev()
        .collect();

    #[cfg(feature = "protocol-v5")]
    {
        use swap::protocol_v5::db::bob::Bob as BobV5;

        if let Ok(protocol_v5) = db.all_protocol_v5_states("bob").await {
            let existing: std::collections::HashSet<String> = swaps_final
                .iter()
                .map(|swap| swap.swap_id.clone())
                .collect();

            for (swap_id, value, date) in protocol_v5 {
                if existing.contains(&swap_id.to_string()) {
                    continue;
                }
                let Ok(state) = serde_json::from_value::<BobV5>(value) else {
                    continue;
                };
                let (status, btc_lock_txid, xmr_lock_txid) = match state {
                    BobV5::Started { .. } => ("SAFELY_ABORTED".to_string(), None, None),
                    // Setup done, lock never signed (declined or timed-out confirmation): nothing to
                    // resume, so not offered to auto-resume (it showed "Swap failed" at the next start).
                    BobV5::ExecutionSetupDone { .. } => ("SAFELY_ABORTED".to_string(), None, None),
                    BobV5::BtcLockReadyToPublish { state3, .. }
                    | BobV5::BtcLocked { state3, .. } => (
                        "BTC_LOCKED".to_string(),
                        Some(state3.tx_lock_id().to_string()),
                        None,
                    ),
                    BobV5::XmrLockProofReceived {
                        state,
                        lock_transfer_proof,
                        ..
                    }
                    | BobV5::XmrLockTransactionSeen {
                        state,
                        lock_transfer_proof,
                        ..
                    } => (
                        "XMR_LOCK_PROOF_RECEIVED".to_string(),
                        Some(state.tx_lock_id().to_string()),
                        Some(lock_transfer_proof.tx_hash().0.to_string()),
                    ),
                    BobV5::XmrLocked { .. } => ("XMR_LOCKED".to_string(), None, None),
                    BobV5::EncSigReadyToBeSent { .. } | BobV5::EncSigSent { .. } => {
                        ("ENC_SIG_SENT".to_string(), None, None)
                    }
                    BobV5::BtcRedeemed(_)
                    | BobV5::XmrRedeemConstructed { .. }
                    | BobV5::XmrRedeemPublished { .. } => {
                        ("BTC_REDEEMED".to_string(), None, None)
                    }
                    BobV5::BtcPunished { .. } => ("PUNISHED".to_string(), None, None),
                    BobV5::WaitingForCancelTimelockExpiration { .. }
                    | BobV5::CancelTimelockExpired(_)
                    | BobV5::BtcCancelled(_) => {
                        ("REFUND_PENDING".to_string(), None, None)
                    }
                    BobV5::BtcCancelPublished(_) => {
                        ("REFUND_PENDING".to_string(), None, None)
                    }
                    // Refund on its way, including the wait to claim a partial refund's
                    // deposit back: still running, resumable.
                    BobV5::BtcRefundPublished(_)
                    | BobV5::BtcEarlyRefundPublished(_)
                    | BobV5::BtcPartialRefundPublished(_)
                    | BobV5::BtcPartiallyRefunded(_)
                    | BobV5::WaitingForReclaimTimelockExpiration { .. }
                    | BobV5::ReclaimTimelockExpired(_)
                    | BobV5::BtcReclaimPublished(_)
                    | BobV5::BtcWithholdPublished(_)
                    | BobV5::BtcMercyPublished(_) => {
                        ("REFUND_PENDING".to_string(), None, None)
                    }
                    // The seller burnt the deposit: the rest was refunded (audit H-1).
                    BobV5::BtcWithheld(_) => ("PARTIALLY_REFUNDED".to_string(), None, None),
                    BobV5::Done(end) => {
                        use swap::protocol_v5::db::bob::BobEndState;
                        let status = match end {
                            BobEndState::SafelyAborted => "SAFELY_ABORTED",
                            BobEndState::XmrRedeemed { .. } => "XMR_REDEEMED",
                            BobEndState::BtcRefunded(_)
                            | BobEndState::BtcEarlyRefunded(_)
                            | BobEndState::BtcReclaimConfirmed(_)
                            | BobEndState::BtcMercyConfirmed(_) => "REFUNDED",
                        };
                        (status.to_string(), None, None)
                    }
                };
                swaps_final.push(SwapData {
                    swap_id: swap_id.to_string(),
                    status,
                    date: swap::database::format_history_date(&date),
                    btc_lock_txid,
                    btc_refund_txid: None,
                    xmr_lock_txid,
                    xmr_redeem_txid: None,
                });
            }
        }
    }

    swaps_final.sort_by(|left, right| right.date.cmp(&left.date));

    let sellers = seller_addresses(&db, &swaps_final).await;
    let amounts = swap_amounts(&db, &swaps_final, &data_dir.join("logs")).await;
    let result = GetHistoryResponse { swaps: swaps_final, sellers, amounts };
    match serde_json::to_string(&result) {
        Ok(response_json) => match env.new_string(response_json) {
            Ok(response) => response.into_inner(),
            Err(error) => {
                tracing::error!(?error, "Failed to allocate history response string");
                std::ptr::null_mut()
            }
        },
        Err(error) => {
            tracing::error!(?error, "Failed to serialize history response");
            empty_history(&env)
        }
    }
}

/// A valid response for the Java side when history cannot be read. The error is
/// logged; crashing the whole app on a locked or corrupt database would hide
/// every other feature.
fn empty_history(env: &JNIEnv<'_>) -> jstring {
    match env.new_string(r#"{"swaps":[]}"#) {
        Ok(response) => response.into_inner(),
        Err(_) => std::ptr::null_mut(),
    }
}

/// Each swap's amounts where they are known. Older-protocol swaps keep every state, and the setup
/// and lock states hold both amounts. A finished v5 swap keeps only its last state, so its amounts
/// come from its log: "V5_BOB_AMOUNTS_AGREED" (BTC and XMR, logged from 0.1.1) or, for older v5
/// swaps, "V5_BOB_AMOUNT_DETERMINED" (BTC only). Swaps with neither are left out.
async fn swap_amounts(
    db: &swap::database::SqliteDatabase,
    swaps: &[SwapData],
    logs_dir: &std::path::Path,
) -> std::collections::HashMap<String, crate::model::get_history_response::SwapAmount> {
    use crate::model::get_history_response::SwapAmount;
    let mut amounts = std::collections::HashMap::new();
    for swap in swaps {
        let Ok(swap_id) = uuid::Uuid::parse_str(&swap.swap_id) else {
            continue;
        };
        let mut found: Option<SwapAmount> = None;
        if let Ok(states) = db.get_all_states(swap_id).await {
            for state in states {
                let amount = match state {
                    State::Bob(BobState::SwapSetupCompleted(state2)) => {
                        Some(SwapAmount { btc_sats: state2.btc_amount().to_sat(), xmr_pico: state2.xmr_amount().as_piconero() })
                    }
                    State::Bob(BobState::BtcLockSigned { state3, .. })
                    | State::Bob(BobState::BtcLocked { state3, .. })
                    | State::Bob(BobState::XmrLockProofReceived { state: state3, .. }) => {
                        Some(SwapAmount { btc_sats: state3.btc_amount().to_sat(), xmr_pico: state3.xmr_amount().as_piconero() })
                    }
                    State::Bob(BobState::Started { btc_amount, .. }) => Some(SwapAmount { btc_sats: btc_amount.to_sat(), xmr_pico: 0 }),
                    _ => None,
                };
                // A state with both amounts wins over one with the BTC amount only.
                if let Some(amount) = amount {
                    if found.map_or(true, |known| known.xmr_pico == 0 && amount.xmr_pico > 0) {
                        found = Some(amount);
                    }
                }
            }
        }
        if found.map_or(true, |known| known.xmr_pico == 0) {
            if let Ok(log) = std::fs::read_to_string(logs_dir.join(format!("swap-{}.log", swap.swap_id))) {
                if let Some(from_log) = amounts_from_log(&log) {
                    if found.map_or(true, |known| from_log.xmr_pico > 0 || known.btc_sats == 0) {
                        found = Some(from_log);
                    }
                }
            }
        }
        if let Some(amount) = found.filter(|amount| amount.btc_sats > 0) {
            amounts.insert(swap.swap_id.clone(), amount);
        }
    }
    amounts
}

/// The amounts in a v5 buy log: the agreed line if present, else the determined BTC amount.
fn amounts_from_log(log: &str) -> Option<crate::model::get_history_response::SwapAmount> {
    use crate::model::get_history_response::SwapAmount;
    let mut btc_only = None;
    for line in log.lines() {
        if !line.contains("V5_BOB_AMOUNT") {
            continue;
        }
        let Ok(value) = serde_json::from_str::<serde_json::Value>(line) else {
            continue;
        };
        let fields = &value["fields"];
        match fields["message"].as_str() {
            Some("V5_BOB_AMOUNTS_AGREED") => {
                let btc_sats = fields["btc_sats"].as_u64().unwrap_or(0);
                if btc_sats > 0 {
                    return Some(SwapAmount { btc_sats, xmr_pico: fields["xmr_pico"].as_u64().unwrap_or(0) });
                }
            }
            Some("V5_BOB_AMOUNT_DETERMINED") => {
                // "0.00099757 BTC"
                let text = fields["amount"].as_str().unwrap_or("");
                let number = text.split_whitespace().next().unwrap_or("");
                if let Ok(amount) = ::bitcoin::Amount::from_str_in(number, ::bitcoin::Denomination::Bitcoin) {
                    btc_only = Some(SwapAmount { btc_sats: amount.to_sat(), xmr_pico: 0 });
                }
            }
            _ => {}
        }
    }
    btc_only
}

/// Each swap's seller as one address: the address it was dialled at, with its peer id. A swap
/// without a peer record (an orphan row) is left out; one without an address shows the peer id.
async fn seller_addresses(
    db: &swap::database::SqliteDatabase,
    swaps: &[SwapData],
) -> std::collections::HashMap<String, String> {
    let mut sellers = std::collections::HashMap::new();
    for swap in swaps {
        let Ok(swap_id) = uuid::Uuid::parse_str(&swap.swap_id) else {
            continue;
        };
        let Ok(peer_id) = db.get_peer_id(swap_id).await else {
            continue;
        };
        let address = db
            .get_addresses(peer_id)
            .await
            .ok()
            .and_then(|addresses| addresses.into_iter().next());
        sellers.insert(swap.swap_id.clone(), seller_address(address.as_ref().map(|a| a.to_string()), &peer_id.to_string()));
    }
    sellers
}

/// The address to show for a seller: its dialled address with "/p2p/<peer id>" (added when the
/// stored address does not carry it), or just "/p2p/<peer id>" when no address is stored.
fn seller_address(address: Option<String>, peer_id: &str) -> String {
    match address {
        Some(address) if address.contains("/p2p/") => address,
        Some(address) => format!("{}/p2p/{}", address.trim_end_matches('/'), peer_id),
        None => format!("/p2p/{}", peer_id),
    }
}

#[cfg(test)]
mod seller_address_tests {
    use super::seller_address;

    #[test]
    fn the_seller_is_shown_with_its_peer_id() {
        assert_eq!(seller_address(Some("/dns4/a.example/tcp/9939".into()), "12D3KooW"), "/dns4/a.example/tcp/9939/p2p/12D3KooW");
        assert_eq!(seller_address(Some("/onion3/abc:9939/p2p/12D3KooW".into()), "12D3KooW"), "/onion3/abc:9939/p2p/12D3KooW");
        assert_eq!(seller_address(None, "12D3KooW"), "/p2p/12D3KooW");
    }

    #[test]
    fn amounts_are_read_from_a_v5_log() {
        use super::amounts_from_log;
        let old = r#"{"fields":{"message":"V5_BOB_AMOUNT_DETERMINED","swap_id":"x","amount":"0.00099757 BTC"}}"#;
        let agreed = r#"{"fields":{"message":"V5_BOB_AMOUNTS_AGREED","swap_id":"x","btc_sats":99757,"xmr_pico":121582521621}}"#;
        let only_btc = amounts_from_log(old).unwrap();
        assert_eq!((only_btc.btc_sats, only_btc.xmr_pico), (99757, 0));
        let both = amounts_from_log(&format!("{old}\n{agreed}")).unwrap();
        assert_eq!((both.btc_sats, both.xmr_pico), (99757, 121582521621));
        assert!(amounts_from_log("{\"fields\":{\"message\":\"V5_BOB_LOCK_PUBLISHED\"}}").is_none());
    }
}

