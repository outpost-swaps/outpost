use serde::Deserialize;
use serde::Serialize;
use crate::model::swap_data::SwapData;

#[derive(Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub(crate) struct GetHistoryResponse {
    pub swaps: Vec<SwapData>,
    /// Swap id -> the seller's address (its multiaddr with /p2p/<peer id>), for swaps whose seller
    /// is recorded. Shown on the History page; swaps without a record are simply missing here.
    #[serde(default)]
    pub sellers: std::collections::HashMap<String, String>,
    /// Swap id -> the swap's amounts, for swaps where they are known (see get_history::swap_amounts).
    #[serde(default)]
    pub amounts: std::collections::HashMap<String, SwapAmount>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub(crate) struct SwapAmount {
    pub btc_sats: u64,
    /// 0 when only the BTC amount is known.
    pub xmr_pico: u64,
}