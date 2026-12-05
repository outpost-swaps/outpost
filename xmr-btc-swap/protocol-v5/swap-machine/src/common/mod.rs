use crate::alice::AliceState;
use crate::alice::is_complete as alice_is_complete;
use crate::bob::BobState;
use crate::bob::is_complete as bob_is_complete;
use anyhow::{Context, Result};
use async_trait::async_trait;
use libp2p::{Multiaddr, PeerId};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use sigma_fun::HashTranscript;
use sigma_fun::ext::dl_secp256k1_ed25519_eq::{CrossCurveDLEQ, CrossCurveDLEQProof};
use std::convert::TryInto;
use std::sync::LazyLock;
use std::time::Duration;
use swap_core::bitcoin;
use swap_core::monero::{self, MoneroAddressPool};
use uuid::Uuid;

/// BIP-341 NUMS point `H = lift_x(SHA256(uncompressed_encoding(G)))`: <https://github.com/bitcoin/bips/blob/master/bip-0341.mediawiki#constructing-and-spending-taproot-outputs>
static PEDERSEN_BLINDING_H_SECP256K1: LazyLock<ecdsa_fun::fun::Point> = LazyLock::new(|| {
    let generator = (*ecdsa_fun::fun::G).normalize().to_bytes_uncompressed();
    let x_coordinate = Sha256::digest(generator).into();

    ecdsa_fun::fun::Point::<ecdsa_fun::fun::marker::EvenY>::from_xonly_bytes(x_coordinate)
        .expect("SHA-256 of the uncompressed secp256k1 generator is a valid x-coordinate")
        .normalize()
});

fn pedersen_blinding_h_ed25519() -> curve25519_dalek_ng::edwards::EdwardsPoint {
    curve25519_dalek_ng::edwards::CompressedEdwardsY::from_slice(
        &monero_oxide_wallet::ed25519::CompressedPoint::H.to_bytes(),
    )
    .decompress()
    .expect("Monero Pedersen H is a valid ed25519 point")
}

pub static CROSS_CURVE_PROOF_SYSTEM: LazyLock<
    CrossCurveDLEQ<HashTranscript<Sha256, rand_chacha::ChaCha20Rng>>,
> = LazyLock::new(|| {
    CrossCurveDLEQ::<HashTranscript<Sha256, rand_chacha::ChaCha20Rng>>::new(
        *PEDERSEN_BLINDING_H_SECP256K1,
        pedersen_blinding_h_ed25519(),
    )
});

#[allow(non_snake_case)]
#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct Message0 {
    pub swap_id: Uuid,
    pub B: bitcoin::PublicKey,
    pub S_b_monero: monero_oxide_ext::PublicKey,
    pub S_b_bitcoin: bitcoin::PublicKey,
    pub dleq_proof_s_b: CrossCurveDLEQProof,
    pub v_b: monero::PrivateViewKey,
    #[serde(with = "swap_serde::bitcoin::address_serde")]
    pub refund_address: bitcoin::Address,
}

#[allow(non_snake_case)]
#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct Message1 {
    pub A: bitcoin::PublicKey,
    pub S_a_monero: monero::PublicKey,
    pub S_a_bitcoin: bitcoin::PublicKey,
    pub dleq_proof_s_a: CrossCurveDLEQProof,
    pub v_a: monero::PrivateViewKey,
    #[serde(with = "swap_serde::bitcoin::address_serde")]
    pub redeem_address: bitcoin::Address,
    #[serde(with = "swap_serde::bitcoin::address_serde")]
    pub punish_address: bitcoin::Address,
    pub fee_rate: bitcoin::SwapFeeRate,
    pub redeem_multiplier: bitcoin::RedeemFeeMultiplier,
    /// The amount of Bitcoin that Bob not get refunded unless Alice decides so.
    /// Introduced in [#675](https://github.com/eigenwallet/core/pull/675) to combat spam.
    pub amnesty_amount: bitcoin::Amount,
}

#[allow(non_snake_case)]
#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct Message2 {
    pub tx_lock_psbt: bitcoin::PartiallySignedTransaction,
    /// One proof per TxLock input that Bob controls the keys behind it.
    pub tx_lock_proofs: Vec<utxo_ownership_proof::OwnershipProof>,
}

/// Binds a TxLock ownership proof to the swap session and the exact lock transaction.
#[allow(non_snake_case)]
pub fn tx_lock_ownership_challenge(
    swap_id: Uuid,
    A: bitcoin::PublicKey,
    B: bitcoin::PublicKey,
    tx_lock_txid: bitcoin::Txid,
) -> utxo_ownership_proof::Challenge {
    let mut context = Vec::with_capacity(16 + 33 + 33 + 32);
    context.extend_from_slice(swap_id.as_bytes());
    context.extend_from_slice(&ecdsa_fun::fun::Point::from(A).to_bytes());
    context.extend_from_slice(&ecdsa_fun::fun::Point::from(B).to_bytes());
    context.extend_from_slice(tx_lock_txid.as_ref());
    utxo_ownership_proof::challenge(&context)
}

#[allow(non_snake_case)]
#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct Message3 {
    pub tx_cancel_sig: bitcoin::Signature,
    // The following fields were reworked in [#675](https://github.com/eigenwallet/core/pull/675).
    // Alice will send either the full refund encsig or signatures for both partial refund
    // and tx refund amnesty.
    pub tx_full_refund_encsig: Option<bitcoin::EncryptedSignature>,
    pub tx_partial_refund_encsig: Option<bitcoin::EncryptedSignature>,
    pub tx_reclaim_sig: Option<bitcoin::Signature>,
}

#[allow(non_snake_case)]
#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct Message4 {
    pub tx_punish_sig: bitcoin::Signature,
    pub tx_cancel_sig: bitcoin::Signature,
    pub tx_early_refund_sig: bitcoin::Signature,
    pub tx_reclaim_sig: Option<bitcoin::Signature>,
    pub tx_withhold_sig: Option<bitcoin::Signature>,
    pub tx_mercy_sig: Option<bitcoin::Signature>,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, thiserror::Error)]
pub enum SetupValidationError {
    #[error("Invalid DLEQ proof")]
    InvalidDleqProof,
    #[error("Anti-spam deposit ratio {ratio} exceeds maximum {max}")]
    AntiSpamDepositRatioTooHigh {
        ratio: rust_decimal::Decimal,
        max: rust_decimal::Decimal,
    },
    #[error("Transaction fee is too low compared to our estimate ({fee} vs {estimate})")]
    TransactionFeeTooLow {
        fee: bitcoin::Amount,
        estimate: bitcoin::Amount,
    },
}

/// Require at least half our local fee estimate for a transaction of
/// `signed_weight`, so the floor holds for the fee rate, not just the absolute
/// fee. Higher fees are allowed.
///
/// The estimate is scaled by vsize directly. It deliberately does not use
/// `bitcoin_wallet::estimate_fee`, whose flat 1,000-sat absolute minimum
/// would regress this to the old flat-floor overpay on small transactions.
///
/// `estimated_rate` must already include the relay minimum.
pub fn sanity_check_transaction_fee_floor(
    proposed_fee: bitcoin::Amount,
    signed_weight: ::bitcoin::Weight,
    estimated_rate: ::bitcoin::FeeRate,
    transfer_amount: bitcoin::Amount,
) -> Result<()> {
    use rust_decimal::prelude::ToPrimitive;

    let estimate = estimated_rate
        .checked_mul_by_weight(signed_weight)
        .context("Failed to estimate transaction fee")?;
    let relative_cap = bitcoin::Amount::from_sat(
        bitcoin_wallet::MAX_RELATIVE_TX_FEE
            .saturating_mul(rust_decimal::Decimal::from(transfer_amount.to_sat()))
            .ceil()
            .to_u64()
            .context("Relative fee cap overflow")?,
    );
    let estimate = estimate
        .min(relative_cap)
        .min(bitcoin_wallet::MAX_ABSOLUTE_TX_FEE);
    let floor = bitcoin::Amount::from_sat(estimate.to_sat() / 2);
    anyhow::ensure!(
        proposed_fee >= floor,
        SetupValidationError::TransactionFeeTooLow {
            fee: proposed_fee,
            estimate,
        }
    );
    Ok(())
}

/// Local acceptance limits, derived without capping the agreed fee schedule.
/// The lower limit is one quarter of our estimate, but never below [`bitcoin::SwapFeeRate::MIN`]
/// (Eigenwallet 5.0.6, #1300: two estimators often disagree, and half failed setups that were fine).
pub fn swap_fee_limits(
    rate: bitcoin::SwapFeeRate,
    amount: bitcoin::Amount,
) -> Result<bitcoin::SwapFeeLimits> {
    use anyhow::Context;
    anyhow::ensure!(rate.0 > 0, "Local fee estimate must be positive");
    Ok(bitcoin::SwapFeeLimits {
        min_rate: bitcoin::SwapFeeRate(rate.0.div_ceil(4).max(bitcoin::SwapFeeRate::MIN.0)),
        max_rate: bitcoin::SwapFeeRate(rate.0.checked_mul(3).context("Fee rate limit overflow")?),
        max_path_fee: bitcoin_wallet::MAX_ABSOLUTE_TX_FEE
            .min(bitcoin::Amount::from_sat(amount.to_sat() / 3)),
    })
}

/// The part of a swap of `swap_amount` that goes into the anti-spam deposit if the taker
/// refunds. ZERO means a full refund, without a deposit output. Ported from Eigenwallet
/// 818608e98 (#1251).
pub fn anti_spam_deposit(
    ratio: rust_decimal::Decimal,
    swap_amount: bitcoin::Amount,
) -> Result<bitcoin::Amount> {
    if ratio == rust_decimal::Decimal::ZERO {
        return Ok(bitcoin::Amount::ZERO);
    }
    let deposit: u64 = rust_decimal::Decimal::from(swap_amount.to_sat())
        .checked_mul(ratio)
        .context("Decimal overflow when the anti-spam deposit is calculated")?
        .floor()
        .try_into()
        .context("The anti-spam deposit does not fit in u64")?;
    anyhow::ensure!(deposit > 0, "Positive anti-spam deposit rounds down to zero");
    Ok(bitcoin::Amount::from_sat(deposit))
}

/// How near [`minimum_swap_amount`] gets to the boundary. The dust limit of the taker's
/// refund address, which a quote does not know, is worth a few hundred satoshi on its own,
/// so an exact answer would be false precision.
pub const MINIMUM_SWAP_AMOUNT_TOLERANCE: bitcoin::Amount = bitcoin::Amount::from_sat(100);

/// The smallest amount in `amounts` that setup accepts for `ratio` and `rate`, or None if
/// setup accepts none of them (Eigenwallet 818608e98, #1251).
///
/// Setup pays for its spending paths out of the swap amount (at most a third of it, see
/// [`swap_fee_limits`]) and withholds any anti-spam deposit from the refund. The fees of the
/// presigned transactions do not change with the amount, so a small swap cannot pay for its
/// refund path when fees are high, and setup rejects it. A quote that offers such an amount
/// as its minimum would fail every buyer who takes it. Every check only gets easier as the
/// amount grows, so a binary search finds the smallest accepted amount.
pub fn minimum_swap_amount(
    amounts: std::ops::RangeInclusive<bitcoin::Amount>,
    ratio: rust_decimal::Decimal,
    rate: bitcoin::SwapFeeRate,
    redeem_multiplier: bitcoin::RedeemFeeMultiplier,
    network: bitcoin::Network,
) -> Option<bitcoin::Amount> {
    if amounts.is_empty() {
        return None;
    }
    let accepts = |amount| setup_accepts_worst_case(amount, ratio, rate, redeem_multiplier, network);
    let (mut smallest, mut largest) = (*amounts.start(), *amounts.end());
    if accepts(smallest).is_ok() {
        return Some(smallest);
    }
    if accepts(largest).is_err() {
        return None;
    }
    while largest.to_sat() - smallest.to_sat() > MINIMUM_SWAP_AMOUNT_TOLERANCE.to_sat() {
        let middle = bitcoin::Amount::from_sat(smallest.to_sat() + (largest.to_sat() - smallest.to_sat()) / 2);
        if accepts(middle).is_ok() {
            largest = middle;
        } else {
            smallest = middle + bitcoin::Amount::ONE_SAT;
        }
    }
    Some(largest)
}

/// Whether setup accepts a swap of `amount`, for the output scripts that need the largest
/// fees and the largest dust limit (a P2WSH output and a P2PKH refund address): the same
/// calculation setup makes, with placeholder keys and addresses.
fn setup_accepts_worst_case(
    amount: bitcoin::Amount,
    ratio: rust_decimal::Decimal,
    rate: bitcoin::SwapFeeRate,
    redeem_multiplier: bitcoin::RedeemFeeMultiplier,
    network: bitcoin::Network,
) -> Result<()> {
    use ::bitcoin::hashes::Hash;
    let largest_output = bitcoin::Address::from_script(
        &::bitcoin::ScriptBuf::new_p2wsh(&::bitcoin::WScriptHash::all_zeros()),
        network,
    )
    .context("Failed to build a placeholder P2WSH address")?;
    let largest_dust = bitcoin::Address::from_script(
        &::bitcoin::ScriptBuf::new_p2pkh(&::bitcoin::PubkeyHash::all_zeros()),
        network,
    )
    .context("Failed to build a placeholder P2PKH address")?;
    let deposit = anti_spam_deposit(ratio, amount)?;
    let limits = swap_fee_limits(rate, amount)?;
    for refund_address in [&largest_output, &largest_dust] {
        calculate_swap_fees(
            bitcoin::SwapFeeInputs {
                a: bitcoin::PublicKey::random(),
                b: bitcoin::PublicKey::random(),
                redeem_address: &largest_output,
                refund_address,
                punish_address: &largest_output,
                lock_amount: amount,
                deposit,
                redeem_multiplier,
            },
            rate,
            limits,
        )?;
    }
    Ok(())
}

pub fn calculate_swap_fees(
    inputs: bitcoin::SwapFeeInputs<'_>,
    rate: bitcoin::SwapFeeRate,
    limits: bitcoin::SwapFeeLimits,
) -> Result<bitcoin::SwapFees> {
    let ratio = rust_decimal::Decimal::from(inputs.deposit.to_sat())
        .checked_div(rust_decimal::Decimal::from(inputs.lock_amount.to_sat()))
        .context("Cannot calculate anti-spam deposit ratio for a zero lock amount")?;
    anyhow::ensure!(
        ratio <= swap_env::config::MAX_ANTI_SPAM_DEPOSIT_RATIO,
        SetupValidationError::AntiSpamDepositRatioTooHigh {
            ratio,
            max: swap_env::config::MAX_ANTI_SPAM_DEPOSIT_RATIO,
        }
    );
    inputs.calculate(rate, limits)
}

#[allow(clippy::large_enum_variant)]
#[derive(Clone, Debug, PartialEq)]
pub enum State {
    Alice(AliceState),
    Bob(BobState),
}

impl State {
    pub fn swap_finished(&self) -> bool {
        match self {
            State::Alice(state) => alice_is_complete(state),
            State::Bob(state) => bob_is_complete(state),
        }
    }
}

impl From<AliceState> for State {
    fn from(alice: AliceState) -> Self {
        Self::Alice(alice)
    }
}

impl From<BobState> for State {
    fn from(bob: BobState) -> Self {
        Self::Bob(bob)
    }
}

#[derive(thiserror::Error, Debug, Clone, Copy, PartialEq, Eq)]
#[error("Not in the role of Alice")]
pub struct NotAlice;

#[derive(thiserror::Error, Debug, Clone, Copy, PartialEq, Eq)]
#[error("Not in the role of Bob")]
pub struct NotBob;

impl TryInto<BobState> for State {
    type Error = NotBob;

    fn try_into(self) -> std::result::Result<BobState, Self::Error> {
        match self {
            State::Alice(_) => Err(NotBob),
            State::Bob(state) => Ok(state),
        }
    }
}

impl TryInto<AliceState> for State {
    type Error = NotAlice;

    fn try_into(self) -> std::result::Result<AliceState, Self::Error> {
        match self {
            State::Alice(state) => Ok(state),
            State::Bob(_) => Err(NotAlice),
        }
    }
}

#[async_trait]
pub trait Database {
    async fn insert_peer_id(&self, swap_id: Uuid, peer_id: PeerId) -> Result<()>;
    async fn get_peer_id(&self, swap_id: Uuid) -> Result<PeerId>;
    async fn insert_monero_address_pool(
        &self,
        swap_id: Uuid,
        address: MoneroAddressPool,
    ) -> Result<()>;
    async fn get_monero_address_pool(&self, swap_id: Uuid) -> Result<MoneroAddressPool>;
    async fn get_monero_addresses(&self) -> Result<Vec<::monero_address::MoneroAddress>>;
    async fn insert_address(&self, peer_id: PeerId, address: Multiaddr) -> Result<()>;
    async fn get_addresses(&self, peer_id: PeerId) -> Result<Vec<Multiaddr>>;
    async fn get_all_peer_addresses(&self) -> Result<Vec<(PeerId, Vec<Multiaddr>)>>;
    async fn get_swap_start_date(&self, swap_id: Uuid) -> Result<String>;
    async fn insert_latest_state(&self, swap_id: Uuid, state: State) -> Result<()>;
    async fn get_state(&self, swap_id: Uuid) -> Result<State>;
    async fn get_states(&self, swap_id: Uuid) -> Result<Vec<State>>;
    async fn all(&self) -> Result<Vec<(PeerId, Uuid, State)>>;
    /// Returns the Alice swaps whose latest state is `Started` or
    /// `BtcLockTransactionSeen` and was recorded at or after `updated_since`
    /// (UTC Unix seconds). Rows that cannot be read are logged and skipped.
    async fn get_alice_swaps_with_pending_tx_lock(
        &self,
        updated_since: i64,
    ) -> Result<Vec<(Uuid, State)>>;
    /// Same as `all` but paginated, and returns the first and last state per
    /// swap. `Alice::Started` does not count as a first state, so swaps whose
    /// lock transaction was never seen are filtered out. Implementations may
    /// also filter out terminally-aborted swaps.
    async fn all_paginated(
        &self,
        limit: u32,
        offset: u32,
    ) -> Result<Vec<(PeerId, Uuid, State, State)>>;

    /// Returns the current (latest) state and the starting state for a swap.
    async fn get_current_and_starting_state(&self, swap_id: Uuid) -> Result<(State, State)> {
        use anyhow::Context;

        let states = self
            .get_states(swap_id)
            .await
            .context("Error fetching all states of swap from database")?;
        let starting = states.first().cloned().context("No states found")?;
        let current = states.last().cloned().context("No states found")?;

        // Sanity check: both states must be from the same role
        match (&current, &starting) {
            (State::Alice(_), State::Alice(_)) | (State::Bob(_), State::Bob(_)) => {}
            _ => anyhow::bail!("Current and starting states have mismatched roles"),
        }

        Ok((current, starting))
    }
    async fn insert_buffered_transfer_proof(
        &self,
        swap_id: Uuid,
        proof: monero::TransferProof,
    ) -> Result<()>;
    async fn get_buffered_transfer_proof(
        &self,
        swap_id: Uuid,
    ) -> Result<Option<monero::TransferProof>>;
    async fn has_swap(&self, swap_id: Uuid) -> Result<bool>;
    /// Persists the peer and the first state of a new swap in one transaction.
    /// Gives up and persists nothing if it cannot get there within `timeout`.
    async fn insert_new_swap(
        &self,
        swap_id: Uuid,
        peer_id: PeerId,
        state: State,
        timeout: Duration,
    ) -> Result<()>;
}

#[cfg(test)]
mod tests {
    use super::*;
    use rand::SeedableRng;

    fn lock_psbt(inputs: usize) -> bitcoin::PartiallySignedTransaction {
        use ::bitcoin::hashes::Hash;
        bitcoin::PartiallySignedTransaction::from_unsigned_tx(bitcoin::Transaction {
            version: ::bitcoin::transaction::Version::TWO,
            lock_time: ::bitcoin::absolute::LockTime::ZERO,
            input: vec![::bitcoin::TxIn::default(); inputs],
            output: vec![::bitcoin::TxOut {
                value: bitcoin::Amount::from_sat(100_000),
                script_pubkey: ::bitcoin::ScriptBuf::new_p2wsh(
                    &::bitcoin::WScriptHash::all_zeros(),
                ),
            }],
        })
        .unwrap()
    }

    fn check_lock_fee_floor_at(fee: u64, inputs: usize, rate: u64) -> Result<()> {
        sanity_check_transaction_fee_floor(
            bitcoin::Amount::from_sat(fee),
            bitcoin::estimated_signed_lock_weight(&lock_psbt(inputs)),
            ::bitcoin::FeeRate::from_sat_per_vb(rate).unwrap(),
            bitcoin::Amount::ONE_BTC,
        )
    }

    fn check_lock_fee_floor(fee: u64, inputs: usize) -> Result<()> {
        check_lock_fee_floor_at(fee, inputs, 10)
    }

    fn fee_too_low(result: Result<()>) -> SetupValidationError {
        *result.unwrap_err().downcast_ref().unwrap()
    }

    #[test]
    fn lock_fee_floor_preserves_the_single_input_boundary() {
        // 122 vB at 10 sat/vB: the fixed-weight estimate rounded up to a virtual byte.
        assert!(check_lock_fee_floor(610, 1).is_ok());
        assert!(check_lock_fee_floor(10_000, 1).is_ok());
        assert_eq!(
            fee_too_low(check_lock_fee_floor(609, 1)),
            SetupValidationError::TransactionFeeTooLow {
                fee: bitcoin::Amount::from_sat(609),
                estimate: bitcoin::Amount::from_sat(1_220),
            }
        );
    }

    #[test]
    fn lock_fee_floor_scales_with_the_number_of_inputs() {
        let inputs = bitcoin::MAX_TX_LOCK_INPUTS;
        // 1,754 vB at 10 sat/vB.
        assert_eq!(
            fee_too_low(check_lock_fee_floor(610, inputs)),
            SetupValidationError::TransactionFeeTooLow {
                fee: bitcoin::Amount::from_sat(610),
                estimate: bitcoin::Amount::from_sat(17_540),
            }
        );
        assert!(check_lock_fee_floor(8_769, inputs).is_err());
        assert!(check_lock_fee_floor(8_770, inputs).is_ok());
    }

    #[test]
    fn lock_fee_floor_scales_by_vsize_instead_of_the_wallet_absolute_minimum() {
        // 122 vB at 1 sat/vB is 122 sats, so the floor is 61 sats. The internal
        // wallet's flat 1,000-sat minimum would make this 500 and reintroduce
        // the old flat-floor overpay (docs/FEES.md).
        assert_eq!(
            fee_too_low(check_lock_fee_floor_at(60, 1, 1)),
            SetupValidationError::TransactionFeeTooLow {
                fee: bitcoin::Amount::from_sat(60),
                estimate: bitcoin::Amount::from_sat(122),
            }
        );
        assert!(check_lock_fee_floor_at(61, 1, 1).is_ok());

        // The same 1 sat/vB floor scales with the number of lock inputs:
        // 1,754 vB is 1,754 sats, so the floor is 877 sats.
        assert!(check_lock_fee_floor_at(876, bitcoin::MAX_TX_LOCK_INPUTS, 1).is_err());
        assert!(check_lock_fee_floor_at(877, bitcoin::MAX_TX_LOCK_INPUTS, 1).is_ok());
    }

    #[test]
    fn pedersen_blinding_generators_are_not_the_curve_generators() {
        let _force_init = &*CROSS_CURVE_PROOF_SYSTEM;

        let secp_generator = (*ecdsa_fun::fun::G).normalize();
        let ed25519_generator = curve25519_dalek_ng::constants::ED25519_BASEPOINT_POINT;
        let blinding_h_ed25519 = pedersen_blinding_h_ed25519();

        assert_ne!(
            *PEDERSEN_BLINDING_H_SECP256K1, secp_generator,
            "secp256k1 Pedersen blinding generator must differ from the curve generator"
        );
        assert_ne!(
            blinding_h_ed25519, ed25519_generator,
            "ed25519 Pedersen blinding generator must differ from the curve generator"
        );
    }

    #[test]
    fn secp256k1_pedersen_blinding_generator_matches_bip341() {
        const BIP341_NUMS_X_COORDINATE: [u8; 32] = [
            0x50, 0x92, 0x9b, 0x74, 0xc1, 0xa0, 0x49, 0x54, 0xb7, 0x8b, 0x4b, 0x60, 0x35, 0xe9,
            0x7a, 0x5e, 0x07, 0x8a, 0x5a, 0x0f, 0x28, 0xec, 0x96, 0xd5, 0x47, 0xbf, 0xee, 0x9a,
            0xce, 0x80, 0x3a, 0xc0,
        ];

        assert_eq!(
            PEDERSEN_BLINDING_H_SECP256K1.coordinates().0,
            BIP341_NUMS_X_COORDINATE
        );
        assert!(PEDERSEN_BLINDING_H_SECP256K1.is_y_even());
    }

    #[test]
    fn honest_cross_curve_proof_verifies() {
        use curve25519_dalek_ng::scalar::Scalar;

        let mut rng = rand_chacha::ChaCha20Rng::from_seed([7u8; 32]);
        let secret = clamp_to_252_bits(Scalar::random(&mut rng));

        let (proof, claim) = CROSS_CURVE_PROOF_SYSTEM.prove(&secret, &mut rng);

        assert!(
            CROSS_CURVE_PROOF_SYSTEM.verify(&proof, claim),
            "an honestly generated cross-curve proof must verify"
        );
    }

    #[test]
    fn cross_curve_proof_does_not_verify_against_mismatched_ed25519_key() {
        use curve25519_dalek_ng::constants::ED25519_BASEPOINT_TABLE;
        use curve25519_dalek_ng::scalar::Scalar;

        let mut rng = rand_chacha::ChaCha20Rng::from_seed([9u8; 32]);
        let secret = clamp_to_252_bits(Scalar::random(&mut rng));

        let (proof, (claim_secp, _claim_ed25519)) =
            CROSS_CURVE_PROOF_SYSTEM.prove(&secret, &mut rng);

        let unrelated_ed25519 =
            &clamp_to_252_bits(Scalar::random(&mut rng)) * &ED25519_BASEPOINT_TABLE;

        assert!(
            !CROSS_CURVE_PROOF_SYSTEM.verify(&proof, (claim_secp, unrelated_ed25519)),
            "a proof must not verify when the ed25519 key has a different discrete log"
        );
    }

    fn clamp_to_252_bits(
        scalar: curve25519_dalek_ng::scalar::Scalar,
    ) -> curve25519_dalek_ng::scalar::Scalar {
        let mut bytes = scalar.to_bytes();
        bytes[31] &= 0b0000_1111;
        curve25519_dalek_ng::scalar::Scalar::from_bytes_mod_order(bytes)
    }
}

#[cfg(test)]
mod minimum_swap_amount_tests {
    use super::*;

    fn accepts(amount: u64, ratio: rust_decimal::Decimal, rate: u64) -> Result<()> {
        setup_accepts_worst_case(
            bitcoin::Amount::from_sat(amount),
            ratio,
            bitcoin::SwapFeeRate(rate),
            bitcoin::RedeemFeeMultiplier::try_from(200).unwrap(),
            bitcoin::Network::Regtest,
        )
    }

    fn smallest_accepted(ratio: rust_decimal::Decimal, rate: u64) -> Option<bitcoin::Amount> {
        minimum_swap_amount(
            bitcoin::Amount::ONE_SAT..=bitcoin::Amount::MAX_MONEY,
            ratio,
            bitcoin::SwapFeeRate(rate),
            bitcoin::RedeemFeeMultiplier::try_from(200).unwrap(),
            bitcoin::Network::Regtest,
        )
    }

    /// The quote offers this amount, so setup must accept it; one tolerance less must fail.
    #[test]
    fn the_minimum_is_the_smallest_amount_setup_accepts() {
        let tolerance = MINIMUM_SWAP_AMOUNT_TOLERANCE.to_sat();
        for ratio in ["0", "0.001", "0.01"] {
            let ratio: rust_decimal::Decimal = ratio.parse().unwrap();
            for rate in [1_000, 2_500, 10_000, 50_000, 100_000] {
                let minimum = smallest_accepted(ratio, rate).unwrap().to_sat();
                accepts(minimum, ratio, rate).unwrap_or_else(|error| {
                    panic!("setup rejects {} sat at ratio {} and {} sat/kvB: {:#}", minimum, ratio, rate, error)
                });
                assert!(accepts(minimum - tolerance - 1, ratio, rate).is_err(), "{} {} {}", minimum, ratio, rate);
                for larger in [minimum + 1, minimum * 2, minimum * 100] {
                    accepts(larger, ratio, rate).unwrap();
                }
            }
        }
    }

    /// Outpost's own sellers ask no deposit and trade from 0.0005 BTC: at a normal fee rate the
    /// configured minimum is kept, at a high one it is raised.
    #[test]
    fn outpost_sellers_keep_their_minimum_unless_fees_are_high() {
        let zero = rust_decimal::Decimal::ZERO;
        let configured = bitcoin::Amount::from_sat(50_000)..=bitcoin::Amount::from_sat(10_000_000);
        let multiplier = bitcoin::RedeemFeeMultiplier::try_from(200).unwrap();
        let low = minimum_swap_amount(configured.clone(), zero, bitcoin::SwapFeeRate(5_000), multiplier, bitcoin::Network::Regtest);
        assert_eq!(low, Some(bitcoin::Amount::from_sat(50_000)), "5 sat/vB keeps the configured minimum");
        let high = minimum_swap_amount(configured, zero, bitcoin::SwapFeeRate(150_000), multiplier, bitcoin::Network::Regtest).unwrap();
        assert!(high > bitcoin::Amount::from_sat(50_000), "150 sat/vB raises the minimum, got {}", high);
        assert!(accepts(high.to_sat(), zero, 150_000).is_ok());
        assert!(accepts(50_000, zero, 150_000).is_err(), "the configured minimum really fails setup at 150 sat/vB");
    }

    #[test]
    fn nothing_is_offered_when_no_amount_can_pay_for_the_refund_path() {
        assert_eq!(smallest_accepted("0.01".parse().unwrap(), 1_000_000), None);
        let tiny = bitcoin::Amount::from_sat(1_000)..=bitcoin::Amount::from_sat(2_000);
        assert_eq!(
            minimum_swap_amount(tiny, rust_decimal::Decimal::ZERO, bitcoin::SwapFeeRate(10_000),
                bitcoin::RedeemFeeMultiplier::try_from(200).unwrap(), bitcoin::Network::Regtest),
            None
        );
    }
}
