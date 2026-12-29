//! The DNS filter. Unlike the rest of this interface it is an object: it keeps
//! the rules, the unanswered queries and the TCP connections between calls.

use std::sync::{Arc, Mutex, MutexGuard, PoisonError};

use focus_core::{DegradedReason, Observation, ProtectionState, Witness};
use focus_protection::DomainPolicy;
use focus_protection::engine::{self, Engine, Output, policy_of};
use focus_protection::{Domain, DomainList};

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
    /// Kept to build the rules again when the user's own entries change.
    rules: Mutex<Rules>,
}

#[derive(Default)]
struct Rules {
    blocked: Vec<String>,
    allowed: Vec<String>,
    lists: Vec<Arc<DomainList>>,
}

impl Rules {
    fn policy(&self) -> DomainPolicy {
        let mut policy = policy_of(&self.blocked, &self.allowed);
        policy.set_lists(self.lists.clone());
        policy
    }
}

/// A list ready to be stored and loaded.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct CompiledList {
    /// The compact form.
    pub bytes: Vec<u8>,
    /// How many domains it holds.
    pub entries: u32,
    /// Lines that did not name a domain.
    pub rejected: u32,
}

/// Compiles a list of domains, one per line or in the form of a hosts file.
#[uniffi::export]
pub fn compile_list(source: Vec<u8>) -> CompiledList {
    let compiled = DomainList::from_text(&String::from_utf8_lossy(&source));
    CompiledList {
        entries: u32::try_from(compiled.list.len()).unwrap_or(u32::MAX),
        rejected: u32::try_from(compiled.rejected).unwrap_or(u32::MAX),
        bytes: compiled.list.to_bytes(),
    }
}

/// How many domains a compiled list holds, or nothing if it can't be read.
#[uniffi::export]
pub fn list_entries(compiled: Vec<u8>) -> Option<u32> {
    let list = DomainList::from_bytes(&compiled).ok()?;
    u32::try_from(list.len()).ok()
}

#[uniffi::export]
impl DnsFilter {
    /// Creates a filter from the user's lists. `seed` should be random.
    #[uniffi::constructor]
    pub fn new(blocked: Vec<String>, allowed: Vec<String>, seed: u64, now_ms: u64) -> Arc<Self> {
        let rules = Rules {
            blocked,
            allowed,
            lists: Vec::new(),
        };
        let engine = Engine::new(rules.policy(), seed, now_ms);
        Arc::new(Self {
            engine: Mutex::new(engine),
            rules: Mutex::new(rules),
        })
    }

    /// Replaces the user's lists.
    pub fn set_rules(&self, blocked: Vec<String>, allowed: Vec<String>) {
        let mut rules = self.rules();
        rules.blocked = blocked;
        rules.allowed = allowed;
        self.engine().set_policy(rules.policy());
    }

    /// Replaces the large lists, given in compact form. One that can't be read is
    /// left out.
    pub fn set_lists(&self, compiled: Vec<Vec<u8>>) {
        let mut rules = self.rules();
        rules.lists = compiled
            .iter()
            .filter_map(|bytes| DomainList::from_bytes(bytes).ok())
            .map(Arc::new)
            .collect();
        self.engine().set_policy(rules.policy());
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

    /// Whether a query for this witness name reached the filter.
    pub fn saw_witness(&self, name: String) -> bool {
        self.engine().saw_witness(&name)
    }

    /// Milliseconds until [`DnsFilter::tick`] is useful, or nothing for now.
    pub fn next_tick_ms(&self, now_ms: u64) -> Option<u64> {
        self.engine().next_tick(now_ms)
    }
}

impl DnsFilter {
    fn rules(&self) -> MutexGuard<'_, Rules> {
        self.rules.lock().unwrap_or_else(PoisonError::into_inner)
    }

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

/// The witness name for one verification. `nonce` should be new each time.
#[uniffi::export]
pub fn witness_name(nonce: u64) -> String {
    format!("{nonce:016x}.{}", engine::WITNESS_SUFFIX)
}

/// What the platform has observed, to decide what to tell the user.
#[derive(Debug, Clone, Copy, uniffi::Record)]
pub struct ProtectionObservation {
    /// The user turned protection on.
    pub wanted: bool,
    /// The system took our VPN away.
    pub revoked: bool,
    /// A VPN that is not ours is active.
    pub other_vpn: bool,
    /// The system's consent for the VPN is in place.
    pub consent: bool,
    /// Strict private DNS is set.
    pub strict_private_dns: bool,
    /// The VPN is established and the filter reads it.
    pub tunnel_up: bool,
    /// Connections outside the VPN are blocked.
    pub lockdown: bool,
    /// Nothing yet, or whether the filter refused the witness.
    pub witness_blocked: Option<bool>,
}

/// What to show. Only [`Protection::Active`] means filtering works.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum Protection {
    /// Not turned on.
    Off,
    /// The system's consent is needed.
    NeedsConsent,
    /// Being verified.
    Checking,
    /// Verified to work.
    Active,
    /// Another VPN is active in its place.
    OtherVpn,
    /// The consent was withdrawn or the VPN removed.
    TurnedOff,
    /// The filter is not running.
    Stopped,
    /// Strict private DNS prevents filtering.
    StrictPrivateDns,
    /// The witness was not refused.
    NotVerified,
    /// The system blocks everything outside the VPN.
    InternetBlocked,
}

/// The state that follows from what was observed.
#[uniffi::export]
pub fn protection_state(seen: ProtectionObservation) -> Protection {
    let state = ProtectionState::observe(Observation {
        wanted: seen.wanted,
        revoked: seen.revoked,
        other_vpn: seen.other_vpn,
        consent: seen.consent,
        strict_private_dns: seen.strict_private_dns,
        tunnel_up: seen.tunnel_up,
        lockdown: seen.lockdown,
        witness: match seen.witness_blocked {
            None => Witness::Pending,
            Some(true) => Witness::Blocked,
            Some(false) => Witness::NotBlocked,
        },
    });
    match state {
        ProtectionState::Off => Protection::Off,
        ProtectionState::NeedsConsent => Protection::NeedsConsent,
        ProtectionState::Checking => Protection::Checking,
        ProtectionState::Active => Protection::Active,
        ProtectionState::Degraded(reason) => match reason {
            DegradedReason::OtherVpn => Protection::OtherVpn,
            DegradedReason::TurnedOff => Protection::TurnedOff,
            DegradedReason::ServiceStopped => Protection::Stopped,
            DegradedReason::StrictPrivateDns => Protection::StrictPrivateDns,
            DegradedReason::NotVerified => Protection::NotVerified,
            DegradedReason::InternetBlocked => Protection::InternetBlocked,
        },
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
