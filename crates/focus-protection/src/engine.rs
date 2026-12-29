//! The DNS server behind the VPN.
//!
//! The platform gives it the packets it reads from the VPN, writes back the
//! packets it returns and sends the queries it hands over to the network's own
//! DNS servers. The engine never touches the network. Nothing is logged.
//!
//! UDP is read by [`crate::packet`]; TCP segments are handled by `smoltcp`, on
//! port 53 only.

mod tcp;

use std::collections::BTreeMap;
use std::net::{IpAddr, Ipv4Addr, Ipv6Addr, SocketAddr};

use crate::dns::{self, Verdict};
use crate::packet::{build_udp, parse_udp};
use crate::{Domain, DomainPolicy};

/// The device's own IPv4 address inside the VPN.
pub const DEVICE_V4: Ipv4Addr = Ipv4Addr::new(10, 111, 0, 1);
/// The IPv4 address of the filtering DNS server.
pub const SERVER_V4: Ipv4Addr = Ipv4Addr::new(10, 111, 0, 2);
/// The device's own IPv6 address inside the VPN.
pub const DEVICE_V6: Ipv6Addr = Ipv6Addr::new(0xfd00, 0xf0c5, 0, 0, 0, 0, 0, 1);
/// The IPv6 address of the filtering DNS server.
pub const SERVER_V6: Ipv6Addr = Ipv6Addr::new(0xfd00, 0xf0c5, 0, 0, 0, 0, 0, 2);

const DNS_PORT: u16 = 53;
/// Queries waiting for the network's answer. Beyond this the oldest is forgotten.
const MAX_PENDING: usize = 256;

/// A query to send to the network's DNS server.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Upstream {
    /// Give it back with the answer.
    pub token: u64,
    /// The DNS message, without a TCP length prefix.
    pub message: Vec<u8>,
    /// Whether the app asked over TCP, and so must the platform.
    pub tcp: bool,
}

/// What the platform has to do.
#[derive(Debug, Default, PartialEq, Eq)]
pub struct Output {
    /// Packets to write to the VPN.
    pub packets: Vec<Vec<u8>>,
    /// Queries to send to the network.
    pub queries: Vec<Upstream>,
}

#[derive(Debug, Clone, Copy)]
enum Asker {
    Udp { app: SocketAddr, server: SocketAddr },
    Tcp(tcp::Connection),
}

#[derive(Debug)]
struct Pending {
    asker: Asker,
    query: Vec<u8>,
}

/// The filtering DNS server. It holds the rules and the unanswered queries.
pub struct Engine {
    policy: DomainPolicy,
    tcp: tcp::Server,
    pending: BTreeMap<u64, Pending>,
    next_token: u64,
}

impl Engine {
    /// Creates a server. `seed` should be random: TCP derives its numbers from it.
    pub fn new(policy: DomainPolicy, seed: u64, now_ms: u64) -> Self {
        Self {
            policy,
            tcp: tcp::Server::new(seed, now_ms),
            pending: BTreeMap::new(),
            next_token: 0,
        }
    }

    /// Replaces the rules. Queries already forwarded are not judged again.
    pub fn set_policy(&mut self, policy: DomainPolicy) {
        self.policy = policy;
    }

    /// Handles one packet read from the VPN. Anything but DNS is ignored.
    pub fn packet(&mut self, packet: &[u8], now_ms: u64) -> Output {
        let mut output = Output::default();
        if let Some(datagram) = parse_udp(packet) {
            if is_server(datagram.destination) {
                self.udp(
                    &mut output,
                    datagram.source,
                    datagram.destination,
                    datagram.payload,
                );
            }
        } else if tcp::is_tcp(packet) {
            self.tcp.receive(packet.to_vec());
            self.run_tcp(&mut output, now_ms);
        }
        output
    }

    /// Delivers the network's answer to a forwarded query, or `None` if there was
    /// none. An answer that does not match the query counts as none.
    pub fn answer(&mut self, token: u64, answer: Option<&[u8]>, now_ms: u64) -> Output {
        let mut output = Output::default();
        let Some(Pending { asker, query }) = self.pending.remove(&token) else {
            return output;
        };
        let message = match answer {
            Some(answer) if dns::answers(answer, &query) => answer.to_vec(),
            _ => dns::server_failure(&query),
        };
        match asker {
            Asker::Udp { app, server } => {
                output.packets.extend(build_udp(server, app, &message));
            }
            Asker::Tcp(connection) => {
                self.tcp.send(connection, &message);
                self.run_tcp(&mut output, now_ms);
            }
        }
        output
    }

    /// Lets TCP retransmit and close. Call it after [`Engine::next_tick`].
    pub fn tick(&mut self, now_ms: u64) -> Output {
        let mut output = Output::default();
        self.run_tcp(&mut output, now_ms);
        output
    }

    /// Milliseconds until [`Engine::tick`] has something to do, or `None` while no
    /// TCP connection is open.
    pub fn next_tick(&mut self, now_ms: u64) -> Option<u64> {
        self.tcp.next_tick(now_ms)
    }

    fn udp(&mut self, output: &mut Output, app: SocketAddr, server: SocketAddr, message: &[u8]) {
        match dns::handle_query(&self.policy, message) {
            Verdict::Answer(answer) => output.packets.extend(build_udp(server, app, &answer)),
            Verdict::Forward => {
                let asker = Asker::Udp { app, server };
                output.queries.push(self.forward(asker, message.to_vec()));
            }
            Verdict::Drop => {}
        }
    }

    fn run_tcp(&mut self, output: &mut Output, now_ms: u64) {
        for (connection, message) in self.tcp.poll(now_ms) {
            match dns::handle_query(&self.policy, &message) {
                Verdict::Answer(answer) => self.tcp.send(connection, &answer),
                Verdict::Forward => {
                    let query = self.forward(Asker::Tcp(connection), message);
                    output.queries.push(query);
                }
                Verdict::Drop => {
                    self.tcp.done(connection);
                }
            }
        }
        // Sends the answers just queued.
        output.packets.extend(self.tcp.flush(now_ms));
    }

    fn forward(&mut self, asker: Asker, query: Vec<u8>) -> Upstream {
        if self.pending.len() >= MAX_PENDING {
            self.pending.pop_first();
        }
        let token = self.next_token;
        self.next_token += 1;
        let tcp = matches!(asker, Asker::Tcp(_));
        let message = query.clone();
        self.pending.insert(token, Pending { asker, query });
        Upstream {
            token,
            message,
            tcp,
        }
    }
}

fn is_server(address: SocketAddr) -> bool {
    address.port() == DNS_PORT
        && match address.ip() {
            IpAddr::V4(ip) => ip == SERVER_V4,
            IpAddr::V6(ip) => ip == SERVER_V6,
        }
}

/// Builds the policy of the user's two lists. Entries that are not valid domains
/// are left out: they were checked with [`Domain::from_user_input`] when added.
pub fn policy_of<S: AsRef<str>>(blocked: &[S], allowed: &[S]) -> DomainPolicy {
    let mut policy = DomainPolicy::new();
    for domain in blocked
        .iter()
        .filter_map(|n| Domain::parse(n.as_ref()).ok())
    {
        policy.block(domain);
    }
    for domain in allowed
        .iter()
        .filter_map(|n| Domain::parse(n.as_ref()).ok())
    {
        policy.allow(domain);
    }
    policy
}

#[cfg(test)]
mod tests;
