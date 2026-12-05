use anyhow::Result;
use futures::{AsyncRead, AsyncWrite};
use libp2p::core::muxing::StreamMuxerBox;
use libp2p::core::transport::Boxed;
use libp2p::core::upgrade::Version;
use libp2p::noise;
use libp2p::{identity, yamux, PeerId, Transport};
use std::time::Duration;

// DoS hardening (upstream 4f46bac0d lineage, final master state): we have 5
// protocols, not more than 2 of which should be active at the same time.
// See notes/libp2p-upgrade-review.md §11.
const MAX_NUM_STREAMS: usize = 5;

/// How long one connection attempt may take, from dial to a finished noise/yamux handshake.
pub const DIAL_TIMEOUT: Duration = Duration::from_secs(20);
/// The same for an onion address: Tor needs 2-8 s to open the circuit, and each handshake
/// round trip then takes several seconds more (measured 2026-11-23: 10 s for the first one).
pub const ONION_DIAL_TIMEOUT: Duration = Duration::from_secs(60);

/// "Completes" a transport by applying the authentication and multiplexing
/// upgrades.
///
/// Even though the actual transport technology in use might be different, for
/// two libp2p applications to be compatible, the authentication and
/// multiplexing upgrades need to be compatible.
pub fn authenticate_and_multiplex<T>(
    transport: Boxed<T>,
    identity: &identity::Keypair,
) -> Result<Boxed<(PeerId, StreamMuxerBox)>>
where
    T: AsyncRead + AsyncWrite + Unpin + Send + 'static,
{
    let auth_upgrade = noise::Config::new(identity)?;
    let mut multiplex_upgrade = yamux::Config::default();

    multiplex_upgrade.set_max_num_streams(MAX_NUM_STREAMS);

    let transport = transport
        .upgrade(Version::V1)
        .authenticate(auth_upgrade)
        .multiplex(multiplex_upgrade)
        .timeout(DIAL_TIMEOUT)
        .map(|(peer, muxer), _| (peer, StreamMuxerBox::new(muxer)))
        .boxed();

    Ok(transport)
}

/// [`authenticate_and_multiplex`] without its timeout, for a caller that times each dial
/// itself (the CLI gives onion addresses longer, see `cli::transport::DialTimeoutByAddress`).
pub fn authenticate_and_multiplex_no_timeout<T>(
    transport: Boxed<T>,
    identity: &identity::Keypair,
) -> Result<Boxed<(PeerId, StreamMuxerBox)>>
where
    T: AsyncRead + AsyncWrite + Unpin + Send + 'static,
{
    let auth_upgrade = noise::Config::new(identity)?;
    let mut multiplex_upgrade = yamux::Config::default();

    multiplex_upgrade.set_max_num_streams(MAX_NUM_STREAMS);

    let transport = transport
        .upgrade(Version::V1)
        .authenticate(auth_upgrade)
        .multiplex(multiplex_upgrade)
        .map(|(peer, muxer), _| (peer, StreamMuxerBox::new(muxer)))
        .boxed();

    Ok(transport)
}
