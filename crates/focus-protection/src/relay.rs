//! Carries all of the device's traffic, so that chosen applications can be cut.
//!
//! The VPN then takes every packet. Lookups go to the filter ([`Engine`]) as
//! before. The rest is relayed: each TCP connection is terminated here by
//! `smoltcp` and matched with a connection of the platform's, and UDP datagrams
//! and pings are passed along. A connection of a cut application is refused.
//!
//! This module does no input or output: it asks a [`Network`] for connections.
//! Nothing is logged.

use std::collections::BTreeMap;
use std::io;
use std::net::{IpAddr, SocketAddr};

use smoltcp::iface::{Config, Interface, SocketHandle, SocketSet};
use smoltcp::socket::tcp::{Socket, SocketBuffer, State};
use smoltcp::time::Instant;
use smoltcp::wire::{HardwareAddress, IpAddress, IpCidr, Ipv4Packet, Ipv6Packet, TcpPacket};

use crate::DomainPolicy;
use crate::engine::tcp::Queues;
use crate::engine::{Engine, Output, SERVER_V4, SERVER_V6};
use crate::packet::{build_icmp, build_udp, parse_udp};

/// The MTU to give the VPN: large packets mean fewer of them to handle.
pub const MTU: usize = 16_384;
/// Connections relayed at once. Another one is refused.
const TCP_FLOWS: usize = 256;
/// UDP exchanges and pings kept at once. The quietest one makes room.
const UDP_FLOWS: usize = 256;
const PING_FLOWS: usize = 16;
/// Held each way for one connection.
const BUFFER: usize = 32 * 1024;
/// How long the far end may take to accept a connection.
const CONNECT_MS: u64 = 30_000;
/// A connection with nothing exchanged for this long is dropped. Push services
/// stay silent for up to half an hour.
const TCP_IDLE_MS: u64 = 2 * 3_600_000;
const UDP_IDLE_MS: u64 = 90_000;
const PING_IDLE_MS: u64 = 10_000;
/// Datagrams taken from one exchange before the others get their turn.
const BURST: usize = 32;

const ICMP: u8 = 1;
const TCP: u8 = 6;
const ICMPV6: u8 = 58;

/// Which transport a connection uses.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Protocol {
    /// A TCP connection.
    Tcp,
    /// A UDP exchange.
    Udp,
}

/// Names one connection, so that the platform can say it has news.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord)]
pub struct FlowId(pub u64);

/// The platform's side of a TCP connection. Nothing blocks: what can't be done
/// yet fails with [`io::ErrorKind::WouldBlock`].
pub trait Stream {
    /// Whether the connection is established.
    fn connected(&mut self) -> io::Result<bool>;
    /// Reads what the far end sent. Zero means that it will send no more.
    fn read(&mut self, buffer: &mut [u8]) -> io::Result<usize>;
    /// Sends as much as can be.
    fn write(&mut self, data: &[u8]) -> io::Result<usize>;
    /// Tells the far end that nothing more will be sent.
    fn shutdown(&mut self);
}

/// The platform's side of a UDP exchange or of a ping. Nothing blocks.
pub trait Datagrams {
    /// Sends one datagram.
    fn send(&mut self, data: &[u8]) -> io::Result<()>;
    /// Receives one datagram.
    fn receive(&mut self, buffer: &mut [u8]) -> io::Result<usize>;
}

/// What the relay needs from the platform.
pub trait Network {
    /// A TCP connection.
    type Tcp: Stream;
    /// A UDP exchange or a ping.
    type Udp: Datagrams;
    /// Whether the application behind this connection may use the network.
    fn allowed(&mut self, protocol: Protocol, source: SocketAddr, destination: SocketAddr) -> bool;
    /// Starts connecting.
    fn connect(&mut self, id: FlowId, destination: SocketAddr) -> io::Result<Self::Tcp>;
    /// Opens a UDP exchange with one destination.
    fn udp(&mut self, id: FlowId, destination: SocketAddr) -> io::Result<Self::Udp>;
    /// Opens a way to ping one destination. Its datagrams are ICMP messages.
    fn ping(&mut self, id: FlowId, destination: IpAddr) -> io::Result<Self::Udp>;
}

type Ends = (SocketAddr, SocketAddr);

enum Phase {
    /// The far end has not answered yet. The application's request waits.
    Connecting { syn: Vec<u8>, since: u64 },
    /// Both sides are connected, or closing.
    Open(SocketHandle),
}

struct Connection<S> {
    id: FlowId,
    remote: S,
    phase: Phase,
    last_activity: u64,
    /// Nothing to read until the platform says otherwise.
    quiet: bool,
    /// The application will send no more, and the far end knows.
    shut: bool,
    /// The far end will send no more.
    ended: bool,
}

struct Exchange<S> {
    id: FlowId,
    remote: S,
    last_activity: u64,
    quiet: bool,
}

/// The relay, with the filter for lookups inside it.
pub struct Relay<N: Network> {
    engine: Engine,
    interface: Interface,
    sockets: SocketSet<'static>,
    queues: Queues,
    connections: BTreeMap<Ends, Connection<N::Tcp>>,
    exchanges: BTreeMap<Ends, Exchange<N::Udp>>,
    pings: BTreeMap<(IpAddr, IpAddr, u16), Exchange<N::Udp>>,
    next_id: u64,
    buffer: Vec<u8>,
}

impl<N: Network> Relay<N> {
    /// Creates a relay. `seed` should be random: TCP derives its numbers from it.
    pub fn new(policy: DomainPolicy, seed: u64, now_ms: u64) -> Self {
        let mut queues = Queues::new(MTU);
        let mut config = Config::new(HardwareAddress::Ip);
        config.random_seed = seed.rotate_left(17);
        let mut interface = Interface::new(config, &mut queues, instant(now_ms));
        interface.update_ip_addrs(|addresses| {
            // Room for one address of each family is part of smoltcp's defaults.
            let _ = addresses.push(IpCidr::new(IpAddress::Ipv4(SERVER_V4), 32));
            let _ = addresses.push(IpCidr::new(IpAddress::Ipv6(SERVER_V6), 128));
        });
        // Accept what is addressed to anyone: a route through our own address says so.
        interface.set_any_ip(true);
        let routes = interface.routes_mut();
        let _ = routes.add_default_ipv4_route(SERVER_V4);
        let _ = routes.add_default_ipv6_route(SERVER_V6);
        Self {
            engine: Engine::new(policy, seed, now_ms),
            interface,
            sockets: SocketSet::new(Vec::new()),
            queues,
            connections: BTreeMap::new(),
            exchanges: BTreeMap::new(),
            pings: BTreeMap::new(),
            next_id: 0,
            buffer: vec![0; MTU],
        }
    }

    /// Replaces the site rules.
    pub fn set_policy(&mut self, policy: DomainPolicy) {
        self.engine.set_policy(policy);
    }

    /// Whether a lookup for this witness name reached the filter.
    pub fn saw_witness(&self, name: &str) -> bool {
        self.engine.saw_witness(name)
    }

    /// Delivers the network's answer to a forwarded lookup.
    pub fn answer(&mut self, token: u64, answer: Option<&[u8]>, now_ms: u64) -> Output {
        self.engine.answer(token, answer, now_ms)
    }

    /// Says that a connection has something to read.
    pub fn ready(&mut self, id: FlowId) {
        for connection in self.connections.values_mut() {
            if connection.id == id {
                connection.quiet = false;
                return;
            }
        }
        for exchange in self.exchanges.values_mut().chain(self.pings.values_mut()) {
            if exchange.id == id {
                exchange.quiet = false;
                return;
            }
        }
    }

    /// How many connections and exchanges are being relayed.
    pub fn flows(&self) -> usize {
        self.connections.len() + self.exchanges.len() + self.pings.len()
    }

    /// Handles one packet read from the VPN. Call [`Relay::pump`] afterwards.
    pub fn packet(&mut self, packet: &[u8], now_ms: u64, network: &mut N) -> Output {
        let mut output = Output::default();
        let Some(header) = Header::read(packet) else {
            return output;
        };
        let to_filter = match header.destination {
            IpAddr::V4(ip) => ip == SERVER_V4,
            IpAddr::V6(ip) => ip == SERVER_V6,
        };
        if to_filter {
            return self.engine.packet(packet, now_ms);
        }
        let destination = header.destination;
        if destination.is_multicast() || destination.is_unspecified() || destination.is_loopback() {
            return output;
        }
        match header.protocol {
            TCP => self.tcp(packet, &header, now_ms, network),
            ICMP | ICMPV6 => self.echo(&header, now_ms, network),
            _ => self.udp(packet, now_ms, network),
        }
        self.drain(now_ms, &mut output);
        output
    }

    /// Moves data between the connections and the application.
    pub fn pump(&mut self, now_ms: u64) -> Output {
        let mut output = self.engine.tick(now_ms);
        self.pump_connections(now_ms);
        self.pump_exchanges(now_ms, &mut output);
        self.pump_pings(now_ms, &mut output);
        self.drain(now_ms, &mut output);
        output
    }

    /// Drops the connections of applications that may no longer use the network.
    pub fn recheck(&mut self, now_ms: u64, network: &mut N) -> Output {
        let refused: Vec<Ends> = self
            .connections
            .keys()
            .filter(|ends| !network.allowed(Protocol::Tcp, ends.0, ends.1))
            .copied()
            .collect();
        for ends in refused {
            if let Some(connection) = self.connections.get(&ends)
                && let Phase::Open(handle) = connection.phase
            {
                // Removed once the reset has been sent.
                self.sockets.get_mut::<Socket>(handle).abort();
            } else if let Some(Connection {
                phase: Phase::Connecting { syn, .. },
                ..
            }) = self.connections.remove(&ends)
            {
                self.queues.incoming.push_back(syn);
            }
        }
        self.exchanges
            .retain(|ends, _| network.allowed(Protocol::Udp, ends.0, ends.1));
        let mut output = Output::default();
        self.drain(now_ms, &mut output);
        output
    }

    /// Milliseconds until [`Relay::pump`] is useful without any news, or `None`.
    pub fn next_tick(&mut self, now_ms: u64) -> Option<u64> {
        let engine = self.engine.next_tick(now_ms);
        let own = if !self.connections.is_empty() {
            let delay = self
                .interface
                .poll_delay(instant(now_ms), &self.sockets)
                .map_or(1000, |delay| delay.total_millis());
            Some(delay.clamp(10, 1000))
        } else if self.flows() > 0 {
            Some(1000)
        } else {
            None
        };
        [engine, own].into_iter().flatten().min()
    }

    fn take_id(&mut self) -> FlowId {
        self.next_id += 1;
        FlowId(self.next_id)
    }

    fn tcp(&mut self, packet: &[u8], header: &Header<'_>, now_ms: u64, network: &mut N) {
        let Ok(segment) = TcpPacket::new_checked(header.payload) else {
            return;
        };
        let source = SocketAddr::new(header.source, segment.src_port());
        let destination = SocketAddr::new(header.destination, segment.dst_port());
        let ends = (source, destination);
        let opening = segment.syn() && !segment.ack() && !segment.rst();
        match self.connections.get(&ends).map(|c| &c.phase) {
            // The application repeats its request: the far end has not answered.
            Some(Phase::Connecting { .. }) => return,
            Some(Phase::Open(_)) => {}
            None if opening
                && destination.port() != 0
                && self.connections.len() < TCP_FLOWS
                && network.allowed(Protocol::Tcp, source, destination) =>
            {
                let id = self.take_id();
                if let Ok(remote) = network.connect(id, destination) {
                    self.connections.insert(
                        ends,
                        Connection {
                            id,
                            remote,
                            phase: Phase::Connecting {
                                syn: packet.to_vec(),
                                since: now_ms,
                            },
                            last_activity: now_ms,
                            quiet: false,
                            shut: false,
                            ended: false,
                        },
                    );
                    return;
                }
            }
            None => {}
        }
        // Without a socket for it, smoltcp answers with a reset.
        self.queues.incoming.push_back(packet.to_vec());
    }

    fn udp(&mut self, packet: &[u8], now_ms: u64, network: &mut N) {
        let Some(datagram) = parse_udp(packet) else {
            return;
        };
        let ends = (datagram.source, datagram.destination);
        if !self.exchanges.contains_key(&ends) {
            if datagram.destination.port() == 0
                || !network.allowed(Protocol::Udp, datagram.source, datagram.destination)
            {
                return;
            }
            make_room(&mut self.exchanges, UDP_FLOWS);
            let id = self.take_id();
            let Ok(remote) = network.udp(id, datagram.destination) else {
                return;
            };
            let exchange = Exchange {
                id,
                remote,
                last_activity: now_ms,
                quiet: false,
            };
            self.exchanges.insert(ends, exchange);
        }
        if let Some(exchange) = self.exchanges.get_mut(&ends) {
            exchange.last_activity = now_ms;
            // A datagram may be lost: that is UDP.
            let _ = exchange.remote.send(datagram.payload);
        }
    }

    fn echo(&mut self, header: &Header<'_>, now_ms: u64, network: &mut N) {
        let request = if header.protocol == ICMP { 8 } else { 128 };
        let &[kind, 0, _, _, high, low, ..] = header.payload else {
            return;
        };
        if kind != request {
            return;
        }
        let key = (
            header.source,
            header.destination,
            u16::from_be_bytes([high, low]),
        );
        if !self.pings.contains_key(&key) {
            make_room(&mut self.pings, PING_FLOWS);
            let id = self.take_id();
            let Ok(remote) = network.ping(id, header.destination) else {
                return;
            };
            let exchange = Exchange {
                id,
                remote,
                last_activity: now_ms,
                quiet: false,
            };
            self.pings.insert(key, exchange);
        }
        if let Some(exchange) = self.pings.get_mut(&key) {
            exchange.last_activity = now_ms;
            let _ = exchange.remote.send(header.payload);
        }
    }

    fn pump_connections(&mut self, now_ms: u64) {
        let mut failed = Vec::new();
        for (ends, connection) in &mut self.connections {
            let handle = match &connection.phase {
                Phase::Open(handle) => *handle,
                Phase::Connecting { syn, since } => {
                    match connection.remote.connected() {
                        Ok(true) => {}
                        Ok(false) if now_ms.saturating_sub(*since) < CONNECT_MS => continue,
                        _ => {
                            // Without a socket for it, the request is refused.
                            self.queues.incoming.push_back(syn.clone());
                            failed.push(*ends);
                            continue;
                        }
                    }
                    let mut socket = Socket::new(
                        SocketBuffer::new(vec![0; BUFFER]),
                        SocketBuffer::new(vec![0; BUFFER]),
                    );
                    socket.set_nagle_enabled(false);
                    socket.set_ack_delay(None);
                    let destination = ends.1;
                    if socket
                        .listen((IpAddress::from(destination.ip()), destination.port()))
                        .is_err()
                    {
                        failed.push(*ends);
                        continue;
                    }
                    let handle = self.sockets.add(socket);
                    // The only socket waiting for a connection takes this one, at once.
                    self.queues.incoming.push_back(syn.clone());
                    self.interface
                        .poll(instant(now_ms), &mut self.queues, &mut self.sockets);
                    connection.phase = Phase::Open(handle);
                    connection.last_activity = now_ms;
                    if self.sockets.get::<Socket>(handle).state() == State::Listen {
                        // The request was malformed: nothing took it.
                        self.sockets.get_mut::<Socket>(handle).abort();
                    }
                    continue;
                }
            };
            let socket = self.sockets.get_mut::<Socket>(handle);
            // From the application to the far end.
            while socket.can_recv() {
                let remote = &mut connection.remote;
                let moved = socket.recv(|data| match remote.write(data) {
                    Ok(length) => (length, Ok(length)),
                    Err(error) => (0, Err(error.kind())),
                });
                match moved {
                    Ok(Ok(length)) if length > 0 => connection.last_activity = now_ms,
                    Ok(Ok(_)) | Ok(Err(io::ErrorKind::WouldBlock)) | Err(_) => break,
                    Ok(Err(_)) => {
                        socket.abort();
                        break;
                    }
                }
            }
            let application_done = matches!(
                socket.state(),
                State::CloseWait | State::LastAck | State::Closing | State::TimeWait
            );
            if application_done && socket.recv_queue() == 0 && !connection.shut {
                connection.remote.shutdown();
                connection.shut = true;
            }
            // From the far end to the application.
            while !connection.quiet && !connection.ended && socket.can_send() {
                let remote = &mut connection.remote;
                let moved = socket.send(|space| match remote.read(space) {
                    Ok(length) => (length, Ok(length)),
                    Err(error) => (0, Err(error.kind())),
                });
                match moved {
                    Ok(Ok(0)) => {
                        connection.ended = true;
                        socket.close();
                    }
                    Ok(Ok(_)) => connection.last_activity = now_ms,
                    Ok(Err(io::ErrorKind::WouldBlock)) => connection.quiet = true,
                    Ok(Err(_)) => {
                        socket.abort();
                        break;
                    }
                    Err(_) => break,
                }
            }
            if now_ms.saturating_sub(connection.last_activity) >= TCP_IDLE_MS {
                socket.abort();
            }
        }
        for ends in failed {
            self.connections.remove(&ends);
        }
    }

    fn pump_exchanges(&mut self, now_ms: u64, output: &mut Output) {
        let buffer = &mut self.buffer;
        self.exchanges.retain(|&(source, destination), exchange| {
            for _ in 0..BURST {
                if exchange.quiet {
                    break;
                }
                match exchange.remote.receive(buffer) {
                    Ok(length) => {
                        exchange.last_activity = now_ms;
                        let Some(data) = buffer.get(..length) else {
                            break;
                        };
                        // One that does not fit in the VPN's packets is dropped.
                        if let Some(packet) = build_udp(destination, source, data)
                            && packet.len() <= MTU
                        {
                            output.packets.push(packet);
                        }
                    }
                    Err(error) if error.kind() == io::ErrorKind::WouldBlock => {
                        exchange.quiet = true
                    }
                    Err(_) => return false,
                }
            }
            now_ms.saturating_sub(exchange.last_activity) < UDP_IDLE_MS
        });
    }

    fn pump_pings(&mut self, now_ms: u64, output: &mut Output) {
        let buffer = &mut self.buffer;
        self.pings
            .retain(|&(source, destination, identifier), exchange| {
                for _ in 0..BURST {
                    if exchange.quiet {
                        break;
                    }
                    match exchange.remote.receive(buffer) {
                        Ok(length) => {
                            let Some(reply) = buffer.get_mut(..length) else {
                                break;
                            };
                            // The platform chose its own identifier: put ours back.
                            let Some(field) = reply.get_mut(4..6) else {
                                continue;
                            };
                            field.copy_from_slice(&identifier.to_be_bytes());
                            output
                                .packets
                                .extend(build_icmp(destination, source, reply));
                        }
                        Err(error) if error.kind() == io::ErrorKind::WouldBlock => {
                            exchange.quiet = true;
                        }
                        Err(_) => return false,
                    }
                }
                now_ms.saturating_sub(exchange.last_activity) < PING_IDLE_MS
            });
    }

    /// Lets smoltcp work, collects its packets and forgets closed connections.
    fn drain(&mut self, now_ms: u64, output: &mut Output) {
        self.interface
            .poll(instant(now_ms), &mut self.queues, &mut self.sockets);
        output.packets.extend(self.queues.outgoing.drain(..));
        let sockets = &mut self.sockets;
        self.connections.retain(|_, connection| {
            let Phase::Open(handle) = connection.phase else {
                return true;
            };
            let closed = sockets.get::<Socket>(handle).state() == State::Closed;
            if closed {
                sockets.remove(handle);
            }
            !closed
        });
    }
}

fn make_room<K: Ord + Clone, S>(exchanges: &mut BTreeMap<K, Exchange<S>>, limit: usize) {
    if exchanges.len() < limit {
        return;
    }
    let quietest = exchanges
        .iter()
        .min_by_key(|(_, exchange)| exchange.last_activity)
        .map(|(key, _)| key.clone());
    if let Some(key) = quietest {
        exchanges.remove(&key);
    }
}

/// What the relay needs to know of an IP packet.
struct Header<'a> {
    source: IpAddr,
    destination: IpAddr,
    protocol: u8,
    payload: &'a [u8],
}

impl<'a> Header<'a> {
    fn read(packet: &'a [u8]) -> Option<Self> {
        match packet.first()? >> 4 {
            4 => {
                let checked = Ipv4Packet::new_checked(packet).ok()?;
                // Fragments are not put back together.
                if checked.more_frags() || checked.frag_offset() != 0 {
                    return None;
                }
                let start = usize::from(checked.header_len());
                let end = usize::from(checked.total_len());
                Some(Self {
                    source: IpAddr::V4(checked.src_addr()),
                    destination: IpAddr::V4(checked.dst_addr()),
                    protocol: u8::from(checked.next_header()),
                    payload: packet.get(start..end)?,
                })
            }
            6 => {
                let checked = Ipv6Packet::new_checked(packet).ok()?;
                let length = usize::from(checked.payload_len());
                Some(Self {
                    source: IpAddr::V6(checked.src_addr()),
                    destination: IpAddr::V6(checked.dst_addr()),
                    protocol: u8::from(checked.next_header()),
                    payload: packet.get(40..40 + length)?,
                })
            }
            _ => None,
        }
    }
}

fn instant(now_ms: u64) -> Instant {
    Instant::from_millis(i64::try_from(now_ms).unwrap_or(i64::MAX))
}

#[cfg(unix)]
pub mod driver;
#[cfg(test)]
mod tests;
