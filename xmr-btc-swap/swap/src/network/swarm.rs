use crate::asb::LatestRate;
use crate::libp2p_ext::MultiAddrExt;
use crate::network::rendezvous::XmrBtcNamespace;
use crate::seed::Seed;
use crate::{asb, bitcoin, cli, env, tor};
use anyhow::{bail, Result};
use libp2p::connection_limits::ConnectionLimits;
use libp2p::core::muxing::StreamMuxerBox;
use libp2p::core::transport::Boxed;
use libp2p::swarm::NetworkBehaviour;
use libp2p::{identity, Multiaddr, PeerId, Swarm};
use std::fmt::Debug;
use std::time::Duration;

/// Builds a swarm on our own transport without `SwarmBuilder`.
///
/// libp2p 0.54's `SwarmBuilder::build()` wraps every transport in a fixed 10 s
/// `TransportTimeout`. That silently overrode the 20 s timeout our transports set in
/// `network::transport::authenticate_and_multiplex`: an onion dial through Tor needs
/// 2-8 s to open the circuit and then the noise/yamux handshake on top, so every onion
/// address (rendezvous points and sellers) failed with "Timeout has been reached" at
/// exactly 10 s, although Tor reached them. Both transports carry their own timeout.
fn build<T>(identity: &identity::Keypair, transport: Boxed<(PeerId, StreamMuxerBox)>, behaviour: T) -> Swarm<T>
where
    T: NetworkBehaviour,
{
    Swarm::new(
        transport,
        behaviour,
        identity.public().to_peer_id(),
        libp2p::swarm::Config::with_tokio_executor().with_idle_connection_timeout(Duration::MAX),
    )
}

#[allow(clippy::too_many_arguments)]
pub async fn asb<LR>(
    seed: &Seed,
    min_buy: bitcoin::Amount,
    max_buy: bitcoin::Amount,
    latest_rate: LR,
    resume_only: bool,
    env_config: env::Config,
    namespace: XmrBtcNamespace,
    rendezvous_addrs: &[Multiaddr],
    tor_socks5_port: u16,
    liquidity: std::sync::Arc<crate::asb::liquidity::Reservations>,
) -> Result<Swarm<asb::Behaviour<LR>>>
where
    LR: LatestRate + Send + 'static + Debug + Clone,
{
    if tor_socks5_port == 0 {
        bail!("Tor is required: refusing to start the ASB without a SOCKS5 proxy");
    }
    let maybe_tor_socks5_port = Some(tor_socks5_port);

    let identity = seed.derive_libp2p_identity_asb();

    let rendezvous_nodes: Vec<PeerId> = rendezvous_addrs
        .iter()
        .map(|addr| {
            addr.extract_peer_id()
                .expect("Rendezvous node address must contain peer ID")
        })
        .collect();

    // DoS hardening: limits on inbound connections (upstream master numbers,
    // hardcoded there as well) — see notes/libp2p-upgrade-review.md §11.
    let connection_limits = ConnectionLimits::default()
        // Limit peers stuck in the handshake phase
        .with_max_pending_incoming(Some(64 * 4))
        .with_max_established_incoming(Some(128 * 4))
        // A single peer only needs one connection; allow 4 for brief overlap during reconnects
        .with_max_established_per_peer(Some(4));

    let behaviour = asb::Behaviour::new(
        min_buy,
        max_buy,
        latest_rate,
        resume_only,
        env_config,
        (identity.clone(), namespace),
        rendezvous_nodes,
        connection_limits,
        liquidity,
    );

    let transport = asb::transport::new(&identity, maybe_tor_socks5_port)?;

    let mut swarm = build(&identity, transport, behaviour);

    for addr in rendezvous_addrs {
        let peer_id = addr
            .extract_peer_id()
            .expect("Rendezvous node address must contain peer ID");

        swarm.add_peer_address(peer_id, addr.clone());
    }

    Ok(swarm)
}

pub async fn asb_with_behaviour<T>(
    identity: identity::Keypair,
    behaviour: T,
    rendezvous_addrs: &[Multiaddr],
    tor_socks5_port: u16,
) -> Result<Swarm<T>>
where
    T: NetworkBehaviour,
{
    if tor_socks5_port == 0 {
        bail!("Tor is required: refusing to start the ASB without a SOCKS5 proxy");
    }

    let transport = asb::transport::new(&identity, Some(tor_socks5_port))?;
    let mut swarm = build(&identity, transport, behaviour);

    for addr in rendezvous_addrs {
        let peer_id = addr
            .extract_peer_id()
            .expect("Rendezvous node address must contain peer ID");
        swarm.add_peer_address(peer_id, addr.clone());
    }

    Ok(swarm)
}

pub async fn cli<T>(
    identity: identity::Keypair,
    tor_socks5_port: u16,
    behaviour: T,
) -> Result<Swarm<T>>
where
    T: NetworkBehaviour,
{
    if tor_socks5_port == 0 {
        bail!("Tor is required: refusing to start the swap CLI without a SOCKS5 proxy");
    }
    let maybe_tor_socks5_port = Some(tor_socks5_port);

    let transport = cli::transport::new(&identity, maybe_tor_socks5_port)?;

    let swarm = build(&identity, transport, behaviour);

    Ok(swarm)
}

#[cfg(test)]
mod tests {
    use super::build;
    use futures::StreamExt;
    use libp2p::core::muxing::StreamMuxerBox;
    use libp2p::core::transport::memory::MemoryTransport;
    use libp2p::core::Transport;
    use libp2p::swarm::{dummy, SwarmEvent};
    use libp2p::{identity, Multiaddr, PeerId};
    use std::time::Duration;

    /// A dial that takes 11 s must end with the transport's own result, not the 10 s
    /// timeout `SwarmBuilder::build()` used to add on top (which broke every onion dial).
    /// Real time on purpose: libp2p's `TransportTimeout` runs on `futures_timer`, which a paused
    /// tokio clock does not move, so a paused test passes with or without the 10 s cap.
    #[tokio::test]
    async fn swarm_adds_no_dial_timeout_of_its_own() {
        let slow = || {
            MemoryTransport::default()
                .and_then(|_, _| async {
                    tokio::time::sleep(Duration::from_secs(11)).await;
                    Err::<(PeerId, StreamMuxerBox), _>(std::io::Error::other("slow handshake finished"))
                })
                .boxed()
        };
        let mut listener = build(&identity::Keypair::generate_ed25519(), slow(), dummy::Behaviour);
        let address: Multiaddr = "/memory/4471".parse().unwrap();
        listener.listen_on(address.clone()).unwrap();
        tokio::spawn(async move { loop { listener.select_next_some().await; } });

        let mut dialer = build(&identity::Keypair::generate_ed25519(), slow(), dummy::Behaviour);
        dialer.dial(address).unwrap();
        let started = std::time::Instant::now();
        let error = loop {
            if let SwarmEvent::OutgoingConnectionError { error, .. } = dialer.select_next_some().await {
                break error.to_string();
            }
        };

        assert!(error.contains("slow handshake finished"), "dial ended with: {error}");
        assert!(started.elapsed() >= Duration::from_secs(11));
    }
}
