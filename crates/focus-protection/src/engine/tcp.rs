//! A few TCP connections to port 53, carried by `smoltcp`.

use std::collections::VecDeque;

use smoltcp::iface::{Config, Interface, SocketHandle, SocketSet};
use smoltcp::phy::{Device, DeviceCapabilities, Medium, RxToken, TxToken};
use smoltcp::socket::tcp::{Socket, SocketBuffer, State};
use smoltcp::time::{Duration, Instant};
use smoltcp::wire::{HardwareAddress, IpAddress, IpCidr};

use super::{DEVICE_V4, DEVICE_V6, DNS_PORT, SERVER_V4, SERVER_V6};
use crate::dns::TcpMessages;

/// Connections served at once. Another one is refused until one closes.
const CONNECTIONS: usize = 8;
const MTU: usize = 1500;
const RECEIVE_BUFFER: usize = 4096;
const SEND_BUFFER: usize = 8192;
/// A connection with nothing exchanged for this long is closed.
const IDLE_MS: u64 = 10_000;
/// Answers one connection may have waiting to be sent.
const MAX_WAITING: usize = 128 * 1024;

/// One connection, told apart from the next one served by the same socket.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(super) struct Connection {
    slot: usize,
    generation: u64,
}

pub(super) fn is_tcp(packet: &[u8]) -> bool {
    let protocol = match packet.first().map(|b| b >> 4) {
        Some(4) => packet.get(9),
        Some(6) => packet.get(6),
        _ => None,
    };
    protocol == Some(&6)
}

pub(super) struct Slot {
    handle: SocketHandle,
    generation: u64,
    messages: TcpMessages,
    waiting: VecDeque<u8>,
    /// Queries received and not answered yet.
    unanswered: usize,
    last_activity: u64,
}

pub(super) struct Server {
    interface: Interface,
    sockets: SocketSet<'static>,
    slots: Vec<Slot>,
    queues: Queues,
}

impl Server {
    pub(super) fn new(seed: u64, now_ms: u64) -> Self {
        let mut queues = Queues::default();
        let mut config = Config::new(HardwareAddress::Ip);
        config.random_seed = seed;
        let mut interface = Interface::new(config, &mut queues, instant(now_ms));
        interface.update_ip_addrs(|addresses| {
            // Room for one address of each family is part of smoltcp's defaults.
            let _ = addresses.push(IpCidr::new(IpAddress::Ipv4(SERVER_V4), 32));
            let _ = addresses.push(IpCidr::new(IpAddress::Ipv6(SERVER_V6), 128));
        });
        // The device is outside the server's one-address network.
        let routes = interface.routes_mut();
        let _ = routes.add_default_ipv4_route(DEVICE_V4);
        let _ = routes.add_default_ipv6_route(DEVICE_V6);

        let mut sockets = SocketSet::new(Vec::new());
        let slots = (0..CONNECTIONS)
            .map(|_| {
                let mut socket = Socket::new(
                    SocketBuffer::new(vec![0; RECEIVE_BUFFER]),
                    SocketBuffer::new(vec![0; SEND_BUFFER]),
                );
                socket.set_timeout(Some(Duration::from_millis(IDLE_MS)));
                Slot {
                    handle: sockets.add(socket),
                    generation: 0,
                    messages: TcpMessages::default(),
                    waiting: VecDeque::new(),
                    unanswered: 0,
                    last_activity: now_ms,
                }
            })
            .collect();
        let mut server = Self {
            interface,
            sockets,
            slots,
            queues,
        };
        server.listen_again();
        server
    }

    pub(super) fn receive(&mut self, packet: Vec<u8>) {
        self.queues.incoming.push_back(packet);
    }

    /// Processes what arrived and returns the complete DNS messages.
    pub(super) fn poll(&mut self, now_ms: u64) -> Vec<(Connection, Vec<u8>)> {
        // The idle time of a new connection starts when it arrives.
        for slot in &mut self.slots {
            if self.sockets.get::<Socket>(slot.handle).state() == State::Listen {
                slot.last_activity = now_ms;
            }
        }
        self.interface
            .poll(instant(now_ms), &mut self.queues, &mut self.sockets);
        let mut messages = Vec::new();
        for (index, slot) in self.slots.iter_mut().enumerate() {
            let socket = self.sockets.get_mut::<Socket>(slot.handle);
            while socket.can_recv() {
                let received = socket.recv(|bytes| {
                    slot.messages.push(bytes);
                    (bytes.len(), bytes.len())
                });
                if !matches!(received, Ok(length) if length > 0) {
                    break;
                }
                slot.last_activity = now_ms;
                while let Some(message) = slot.messages.next_message() {
                    let connection = Connection {
                        slot: index,
                        generation: slot.generation,
                    };
                    slot.unanswered += 1;
                    messages.push((connection, message));
                }
            }
        }
        messages
    }

    /// Queues an answer, unless its connection is gone.
    pub(super) fn send(&mut self, connection: Connection, message: &[u8]) {
        let Some(slot) = self.done(connection) else {
            return;
        };
        match TcpMessages::frame(message) {
            Some(framed) if slot.waiting.len() + framed.len() <= MAX_WAITING => {
                slot.waiting.extend(framed);
            }
            _ => {
                let handle = slot.handle;
                self.sockets.get_mut::<Socket>(handle).abort();
            }
        }
    }

    /// Notes that a query of the connection needs no further answer.
    pub(super) fn done(&mut self, connection: Connection) -> Option<&mut Slot> {
        let slot = self.slots.get_mut(connection.slot)?;
        if slot.generation != connection.generation {
            return None;
        }
        slot.unanswered = slot.unanswered.saturating_sub(1);
        Some(slot)
    }

    /// Moves queued answers into the sockets, closes finished connections and
    /// returns the packets to write.
    pub(super) fn flush(&mut self, now_ms: u64) -> Vec<Vec<u8>> {
        for slot in &mut self.slots {
            let socket = self.sockets.get_mut::<Socket>(slot.handle);
            while socket.can_send() && !slot.waiting.is_empty() {
                let (first, _) = slot.waiting.as_slices();
                let Ok(sent) = socket.send_slice(first) else {
                    break;
                };
                if sent == 0 {
                    break;
                }
                slot.waiting.drain(..sent);
                slot.last_activity = now_ms;
            }
            let finished = socket.state() == State::CloseWait
                && slot.unanswered == 0
                && slot.waiting.is_empty();
            if finished {
                socket.close();
            } else if socket.state() != State::Listen
                && now_ms.saturating_sub(slot.last_activity) >= IDLE_MS
            {
                socket.abort();
            }
        }
        self.interface
            .poll(instant(now_ms), &mut self.queues, &mut self.sockets);
        self.listen_again();
        self.queues.outgoing.drain(..).collect()
    }

    pub(super) fn next_tick(&mut self, now_ms: u64) -> Option<u64> {
        let open = self
            .slots
            .iter()
            .any(|slot| self.sockets.get::<Socket>(slot.handle).state() != State::Listen);
        open.then(|| {
            self.interface
                .poll_delay(instant(now_ms), &self.sockets)
                .map_or(1000, |delay| delay.total_millis())
                .clamp(10, 1000)
        })
    }

    fn listen_again(&mut self) {
        for slot in &mut self.slots {
            let socket = self.sockets.get_mut::<Socket>(slot.handle);
            if !socket.is_open() {
                slot.generation += 1;
                slot.messages = TcpMessages::default();
                slot.waiting.clear();
                slot.unanswered = 0;
                // Fails only for port zero or an open socket.
                let _ = socket.listen(DNS_PORT);
            }
        }
    }
}

fn instant(now_ms: u64) -> Instant {
    Instant::from_millis(i64::try_from(now_ms).unwrap_or(i64::MAX))
}

/// The "network card" of `smoltcp`: packets in, packets out.
pub(crate) struct Queues {
    pub(crate) incoming: VecDeque<Vec<u8>>,
    pub(crate) outgoing: VecDeque<Vec<u8>>,
    mtu: usize,
}

impl Queues {
    pub(crate) fn new(mtu: usize) -> Self {
        Self {
            incoming: VecDeque::new(),
            outgoing: VecDeque::new(),
            mtu,
        }
    }
}

impl Default for Queues {
    fn default() -> Self {
        Self::new(MTU)
    }
}

pub(crate) struct Incoming(Vec<u8>);
pub(crate) struct Outgoing<'a>(&'a mut VecDeque<Vec<u8>>);

impl RxToken for Incoming {
    fn consume<R, F: FnOnce(&[u8]) -> R>(self, read: F) -> R {
        read(&self.0)
    }
}

impl TxToken for Outgoing<'_> {
    fn consume<R, F: FnOnce(&mut [u8]) -> R>(self, length: usize, write: F) -> R {
        let mut packet = vec![0; length];
        let result = write(&mut packet);
        self.0.push_back(packet);
        result
    }
}

impl Device for Queues {
    type RxToken<'a> = Incoming;
    type TxToken<'a> = Outgoing<'a>;

    fn receive(&mut self, _: Instant) -> Option<(Incoming, Outgoing<'_>)> {
        let packet = self.incoming.pop_front()?;
        Some((Incoming(packet), Outgoing(&mut self.outgoing)))
    }

    fn transmit(&mut self, _: Instant) -> Option<Outgoing<'_>> {
        Some(Outgoing(&mut self.outgoing))
    }

    fn capabilities(&self) -> DeviceCapabilities {
        let mut capabilities = DeviceCapabilities::default();
        capabilities.medium = Medium::Ip;
        capabilities.max_transmission_unit = self.mtu;
        capabilities
    }
}
