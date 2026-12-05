//! One rule for every Rust client: a destination that is not on this machine or
//! the user's own network is only reached through Tor. A missing Tor port is an
//! error, never "connect directly".

use anyhow::{bail, Result};
use std::net::IpAddr;
use url::Url;

/// Whether an IP address is on this machine or the user's own network: loopback,
/// the private IPv4 ranges (10/8, 172.16/12, 192.168/16), IPv4 link-local
/// (169.254/16), IPv6 unique-local (fc00::/7) and IPv6 link-local (fe80::/10).
/// Tor refuses these addresses, so a server there can only be reached directly,
/// and such a connection never leaves the user's network.
pub fn ip_is_local(ip: IpAddr) -> bool {
    match ip {
        IpAddr::V4(v4) => v4.is_loopback() || v4.is_private() || v4.is_link_local(),
        IpAddr::V6(v6) => {
            let first = v6.segments()[0];
            v6.is_loopback() || (first & 0xfe00) == 0xfc00 || (first & 0xffc0) == 0xfe80
        }
    }
}

/// Whether a host (an IP literal without brackets, or a name) is on this machine or
/// the user's own network. Names count only as `localhost` or a multicast-DNS
/// `*.local` name (how Umbrel and Start9 boxes are reached); any other name goes
/// through Tor even if it would resolve to a private address.
pub fn host_is_local(host: &str) -> bool {
    let host = host.trim_end_matches('.');
    if host.eq_ignore_ascii_case("localhost") {
        return true;
    }
    if let Ok(ip) = host.parse::<IpAddr>() {
        return ip_is_local(ip);
    }
    let lower = host.to_ascii_lowercase();
    lower.len() > ".local".len() && lower.ends_with(".local")
}

/// Whether `url` points at this machine or the user's own network.
pub fn url_is_local(url: &Url) -> bool {
    match url.host() {
        Some(url::Host::Domain(domain)) => {
            // Non-special schemes such as `tcp://` keep an IP literal as a
            // "domain" string (brackets kept for IPv6), so strip and parse it.
            host_is_local(domain.trim_start_matches('[').trim_end_matches(']'))
        }
        Some(url::Host::Ipv4(ip)) => ip_is_local(IpAddr::V4(ip)),
        Some(url::Host::Ipv6(ip)) => ip_is_local(IpAddr::V6(ip)),
        None => false,
    }
}

/// The SOCKS5h proxy URL to use for `destination`.
///
/// - local destination: `None` (no proxy needed, nothing leaves the machine)
/// - otherwise with a Tor port: `socks5h://127.0.0.1:<port>` (DNS resolved by Tor)
/// - otherwise (port 0): an error, so the caller cannot go out directly
pub fn socks_proxy_for(tor_socks5_port: u16, destination: &Url) -> Result<Option<String>> {
    if url_is_local(destination) {
        return Ok(None);
    }
    if tor_socks5_port == 0 {
        bail!(
            "refusing to connect to {} without Tor: no Tor SOCKS port is configured",
            destination.host_str().unwrap_or("a remote host")
        );
    }
    Ok(Some(format!("socks5h://127.0.0.1:{tor_socks5_port}")))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn url(s: &str) -> Url {
        Url::parse(s).unwrap()
    }

    #[test]
    fn a_remote_destination_without_a_tor_port_is_refused() {
        assert!(socks_proxy_for(0, &url("https://dojo.example/v2")).is_err());
        assert!(socks_proxy_for(0, &url("http://abcdefghijklmnop.onion/test/v2")).is_err());
    }

    #[test]
    fn a_remote_destination_uses_socks5h_through_the_tor_port() {
        assert_eq!(
            socks_proxy_for(9050, &url("https://dojo.example/v2")).unwrap().as_deref(),
            Some("socks5h://127.0.0.1:9050")
        );
    }

    #[test]
    fn a_local_destination_needs_no_proxy_even_without_a_tor_port() {
        assert_eq!(socks_proxy_for(0, &url("http://127.0.0.1:8080/")).unwrap(), None);
        assert_eq!(socks_proxy_for(0, &url("http://localhost:8080/")).unwrap(), None);
        assert_eq!(socks_proxy_for(0, &url("http://[::1]:8080/")).unwrap(), None);
    }

    #[test]
    fn a_non_special_scheme_loopback_literal_is_still_local() {
        assert!(url_is_local(&url("tcp://127.0.0.1:50001")));
        assert!(url_is_local(&url("tcp://localhost:50001")));
        assert!(url_is_local(&url("tcp://[::1]:50001")));
        assert!(!url_is_local(&url("tcp://abcdefghijklmnop.onion:50001")));
    }

    /// A server on the user's own network (an Umbrel or Start9 box, a node on the LAN) is
    /// reached directly: Tor refuses private addresses, so through Tor it could never work,
    /// and the connection never leaves the user's network.
    #[test]
    fn home_network_addresses_are_local() {
        for host in [
            "10.0.0.5", "10.255.255.255", "172.16.0.1", "172.31.255.254", "192.168.1.20",
            "169.254.10.10", "[fd12:3456:789a::1]", "[fe80::1]", "umbrel.local", "Start9.LOCAL",
        ] {
            assert!(url_is_local(&url(&format!("tcp://{host}:50001"))), "{host}");
            assert!(url_is_local(&url(&format!("http://{host}:18081/"))), "{host}");
            assert_eq!(socks_proxy_for(9050, &url(&format!("http://{host}:18081/"))).unwrap(), None, "{host}");
            assert!(host_is_local(host.trim_start_matches('[').trim_end_matches(']')), "{host}");
        }
    }

    #[test]
    fn public_and_lookalike_addresses_are_not_local() {
        for host in [
            "8.8.8.8", "172.15.0.1", "172.32.0.1", "11.0.0.1", "100.64.0.1", "192.169.0.1",
            "[2001:db8::1]", "192.168.1.20.evil.example", "umbrel.local.evil.example",
            "local", "evil-local", "abcdefghijklmnop.onion",
        ] {
            assert!(!url_is_local(&url(&format!("tcp://{host}:50001"))), "{host}");
            assert!(!url_is_local(&url(&format!("http://{host}:18081/"))), "{host}");
        }
    }

    #[test]
    fn lookalike_hosts_are_not_local() {
        assert!(!url_is_local(&url("http://127.0.0.1.evil.example/")));
        assert!(!url_is_local(&url("http://localhost.evil.example/")));
    }
}
