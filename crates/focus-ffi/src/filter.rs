//! The DNS filter. Unlike the rest of this interface it is an object: it keeps
//! the rules, the unanswered queries and the TCP connections between calls.

use std::sync::{Arc, Mutex, MutexGuard, PoisonError};

use focus_protection::Domain;
use focus_protection::engine::{self, Engine, Output, policy_of};

/// Addresses the platform gives to the VPN.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FilterAddresses {
    /// The device's IPv4 address inside the VPN.
    pub device_v4: String,
    /// The IPv4 DNS server to announce, and the only IPv4 route.
    pub server_v4: String,
    /// The device's IPv6 address inside the VPN.
    pub device_v6: String,
    /// The IPv6 DNS server to announce, and the only IPv6 route.
    pub server_v6: String,
}

/// A query to send to the network's DNS server.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct UpstreamQuery {
    /// Give it back with the answer.
    pub token: u64,
    /// The DNS message, without a TCP length prefix.
    pub message: Vec<u8>,
    /// Whether to send it over TCP.
    pub tcp: bool,
}

/// What the platform has to do.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FilterOutput {
    /// Packets to write to the VPN.
    pub packets: Vec<Vec<u8>>,
    /// Queries to send to the network.
    pub queries: Vec<UpstreamQuery>,
}

/// The filtering DNS server behind the VPN.
#[derive(uniffi::Object)]
pub struct DnsFilter {
    engine: Mutex<Engine>,
}

#[uniffi::export]
impl DnsFilter {
    /// Creates a filter from the user's lists. `seed` should be random.
    #[uniffi::constructor]
    pub fn new(blocked: Vec<String>, allowed: Vec<String>, seed: u64, now_ms: u64) -> Arc<Self> {
        let engine = Engine::new(policy_of(&blocked, &allowed), seed, now_ms);
        Arc::new(Self {
            engine: Mutex::new(engine),
        })
    }

    /// Replaces the user's lists.
    pub fn set_rules(&self, blocked: Vec<String>, allowed: Vec<String>) {
        self.engine().set_policy(policy_of(&blocked, &allowed));
    }

    /// Handles one packet read from the VPN.
    pub fn packet(&self, packet: Vec<u8>, now_ms: u64) -> FilterOutput {
        self.engine().packet(&packet, now_ms).into()
    }

    /// Delivers the network's answer to a query, or nothing if there was none.
    pub fn answer(&self, token: u64, answer: Option<Vec<u8>>, now_ms: u64) -> FilterOutput {
        self.engine()
            .answer(token, answer.as_deref(), now_ms)
            .into()
    }

    /// Lets TCP retransmit and close.
    pub fn tick(&self, now_ms: u64) -> FilterOutput {
        self.engine().tick(now_ms).into()
    }

    /// Milliseconds until [`DnsFilter::tick`] is useful, or nothing for now.
    pub fn next_tick_ms(&self, now_ms: u64) -> Option<u64> {
        self.engine().next_tick(now_ms)
    }
}

impl DnsFilter {
    fn engine(&self) -> MutexGuard<'_, Engine> {
        // A panic is already reported to the caller, which restarts the filter.
        self.engine.lock().unwrap_or_else(PoisonError::into_inner)
    }
}

/// The addresses the filter answers on.
#[uniffi::export]
pub fn filter_addresses() -> FilterAddresses {
    FilterAddresses {
        device_v4: engine::DEVICE_V4.to_string(),
        server_v4: engine::SERVER_V4.to_string(),
        device_v6: engine::DEVICE_V6.to_string(),
        server_v6: engine::SERVER_V6.to_string(),
    }
}

/// The domain to block or allow for what a person typed, if it names a site.
#[uniffi::export]
pub fn domain_from_input(input: String) -> Option<String> {
    Domain::from_user_input(&input)
        .ok()
        .map(|domain| domain.as_str().to_owned())
}

impl From<Output> for FilterOutput {
    fn from(output: Output) -> Self {
        Self {
            packets: output.packets,
            queries: output
                .queries
                .into_iter()
                .map(|query| UpstreamQuery {
                    token: query.token,
                    message: query.message,
                    tcp: query.tcp,
                })
                .collect(),
        }
    }
}
