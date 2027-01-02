//! Runs a [`Relay`] on the real VPN and real sockets, on one thread.

use std::fs::File;
use std::io::{self, Read, Write};
use std::net::{IpAddr, Shutdown, SocketAddr};
use std::os::fd::{AsRawFd, RawFd};
use std::sync::atomic::{AtomicBool, AtomicU8, AtomicU64, Ordering};
use std::sync::mpsc::{Receiver, Sender, channel};
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};
use std::time::Instant;

use mio::net::{TcpStream, UdpSocket};
use mio::unix::SourceFd;
use mio::{Events, Interest, Poll, Registry, Token, Waker};
use socket2::{Domain, Protocol as SocketProtocol, Socket, Type};

use super::{Datagrams, FlowId, MTU, Network, Protocol, Relay, Stream};
use crate::DomainPolicy;
use crate::engine::{Output, Upstream};

const TUN: Token = Token(0);
const WAKER: Token = Token(1);
/// Tokens of connections come after the two above.
const FIRST_FLOW: usize = 2;
/// Packets read from the VPN before the connections get their turn.
const BURST: usize = 128;

/// What the relay asks of the application that runs it.
pub trait Host: Send + Sync + 'static {
    /// Keeps a socket's traffic out of the VPN.
    fn protect(&self, socket: RawFd) -> bool;
    /// Whether the application behind a connection may use the network.
    fn allowed(&self, protocol: Protocol, source: SocketAddr, destination: SocketAddr) -> bool;
    /// Sends a lookup to the network; the answer comes back through [`Handle::answer`].
    fn resolve(&self, query: Upstream);
}

/// What the relay's thread is doing and how much went through, to find out where a relay
/// that stopped answering is stuck. Counts only: nothing about who asked what.
#[derive(Default)]
pub struct Progress {
    doing: AtomicU8,
    turns: AtomicU64,
    read: AtomicU64,
    written: AtomicU64,
    refused_writes: AtomicU64,
    queries: AtomicU64,
    answers: AtomicU64,
}

const WAITING: u8 = 0;
const LOCKING: u8 = 1;
const HANDLING: u8 = 2;
const ASKING_ALLOWED: u8 = 3;
const PROTECTING: u8 = 4;
const WRITING: u8 = 5;
const RESOLVING: u8 = 6;

impl Progress {
    fn now_doing(&self, what: u8) -> u8 {
        self.doing.swap(what, Ordering::Relaxed)
    }

    fn add(counter: &AtomicU64) {
        counter.fetch_add(1, Ordering::Relaxed);
    }

    /// One line, readable while the relay is stuck: it takes no lock.
    pub fn describe(&self) -> String {
        const NAMES: [&str; 7] = [
            "waiting",
            "locking",
            "handling",
            "asking who may connect",
            "protecting a socket",
            "writing to the VPN",
            "passing a lookup on",
        ];
        let get = |counter: &AtomicU64| counter.load(Ordering::Relaxed);
        format!(
            "doing: {}; turns: {}; packets read: {}; written: {}; refused writes: {}; \
             lookups passed on: {}; answers: {}",
            NAMES
                .get(usize::from(self.doing.load(Ordering::Relaxed)))
                .unwrap_or(&"?"),
            get(&self.turns),
            get(&self.read),
            get(&self.written),
            get(&self.refused_writes),
            get(&self.queries),
            get(&self.answers),
        )
    }
}

/// The relay's connections, made of the system's sockets.
pub struct Sockets {
    registry: Registry,
    host: Arc<dyn Host>,
    progress: Arc<Progress>,
}

/// A TCP connection of the system's.
pub struct SystemStream(TcpStream);

/// A UDP or ping socket of the system's.
pub struct SystemDatagrams(UdpSocket);

impl Sockets {
    fn socket(&self, address: IpAddr, kind: Type, protocol: SocketProtocol) -> io::Result<Socket> {
        let socket = Socket::new(
            Domain::for_address(SocketAddr::new(address, 0)),
            kind,
            Some(protocol),
        )?;
        socket.set_nonblocking(true)?;
        // Without this, its packets would come back through the VPN, and loop.
        let before = self.progress.now_doing(PROTECTING);
        let protected = self.host.protect(socket.as_raw_fd());
        self.progress.now_doing(before);
        if !protected {
            return Err(io::ErrorKind::PermissionDenied.into());
        }
        Ok(socket)
    }

    fn datagrams(
        &self,
        id: FlowId,
        destination: SocketAddr,
        protocol: SocketProtocol,
    ) -> io::Result<SystemDatagrams> {
        let socket = self.socket(destination.ip(), Type::DGRAM, protocol)?;
        socket.connect(&destination.into())?;
        let mut socket = UdpSocket::from_std(socket.into());
        self.registry
            .register(&mut socket, token(id), Interest::READABLE)?;
        Ok(SystemDatagrams(socket))
    }
}

fn token(id: FlowId) -> Token {
    Token(usize::try_from(id.0).unwrap_or(usize::MAX - FIRST_FLOW) + FIRST_FLOW)
}

impl Network for Sockets {
    type Tcp = SystemStream;
    type Udp = SystemDatagrams;

    fn allowed(&mut self, protocol: Protocol, source: SocketAddr, destination: SocketAddr) -> bool {
        let before = self.progress.now_doing(ASKING_ALLOWED);
        let allowed = self.host.allowed(protocol, source, destination);
        self.progress.now_doing(before);
        allowed
    }

    fn connect(&mut self, id: FlowId, destination: SocketAddr) -> io::Result<SystemStream> {
        let socket = self.socket(destination.ip(), Type::STREAM, SocketProtocol::TCP)?;
        match socket.connect(&destination.into()) {
            Ok(()) => {}
            Err(error) if error.raw_os_error() == Some(libc::EINPROGRESS) => {}
            Err(error) => return Err(error),
        }
        let mut stream = TcpStream::from_std(socket.into());
        self.registry.register(
            &mut stream,
            token(id),
            Interest::READABLE | Interest::WRITABLE,
        )?;
        Ok(SystemStream(stream))
    }

    fn udp(&mut self, id: FlowId, destination: SocketAddr) -> io::Result<SystemDatagrams> {
        self.datagrams(id, destination, SocketProtocol::UDP)
    }

    fn ping(&mut self, id: FlowId, destination: IpAddr) -> io::Result<SystemDatagrams> {
        let protocol = if destination.is_ipv4() {
            SocketProtocol::ICMPV4
        } else {
            SocketProtocol::ICMPV6
        };
        self.datagrams(id, SocketAddr::new(destination, 0), protocol)
    }
}

impl Stream for SystemStream {
    fn connected(&mut self) -> io::Result<bool> {
        if let Some(error) = self.0.take_error()? {
            return Err(error);
        }
        match self.0.peer_addr() {
            Ok(_) => Ok(true),
            Err(error) if error.kind() == io::ErrorKind::NotConnected => Ok(false),
            Err(error) => Err(error),
        }
    }

    fn read(&mut self, buffer: &mut [u8]) -> io::Result<usize> {
        self.0.read(buffer)
    }

    fn write(&mut self, data: &[u8]) -> io::Result<usize> {
        self.0.write(data)
    }

    fn shutdown(&mut self) {
        // It may be closed already.
        let _ = self.0.shutdown(Shutdown::Write);
    }
}

impl Datagrams for SystemDatagrams {
    fn send(&mut self, data: &[u8]) -> io::Result<()> {
        self.0.send(data).map(drop)
    }

    fn receive(&mut self, buffer: &mut [u8]) -> io::Result<usize> {
        self.0.recv(buffer)
    }
}

enum Command {
    Answer(u64, Option<Vec<u8>>),
    Recheck,
}

/// Talks to a running relay from other threads.
pub struct Handle {
    relay: Arc<Mutex<Relay<Sockets>>>,
    commands: Sender<Command>,
    waker: Waker,
    stopped: Arc<AtomicBool>,
    progress: Arc<Progress>,
}

impl Handle {
    /// What the relay's thread is doing, with its counts.
    pub fn progress(&self) -> String {
        self.progress.describe()
    }

    /// Delivers the network's answer to a lookup.
    pub fn answer(&self, token: u64, answer: Option<Vec<u8>>) {
        self.send(Command::Answer(token, answer));
    }

    /// Asks again which applications may use the network, and cuts the others.
    pub fn recheck(&self) {
        self.send(Command::Recheck);
    }

    /// Replaces the site rules.
    pub fn set_policy(&self, policy: DomainPolicy) {
        lock(&self.relay).set_policy(policy);
    }

    /// Whether a lookup for this witness name reached the filter.
    pub fn saw_witness(&self, name: &str) -> bool {
        lock(&self.relay).saw_witness(name)
    }

    /// Makes [`Runner::run`] return.
    pub fn stop(&self) {
        self.stopped.store(true, Ordering::Release);
        // If this fails, the next packet or timer ends the loop.
        let _ = self.waker.wake();
    }

    fn send(&self, command: Command) {
        if self.commands.send(command).is_ok() {
            let _ = self.waker.wake();
        }
    }
}

fn lock(relay: &Mutex<Relay<Sockets>>) -> MutexGuard<'_, Relay<Sockets>> {
    relay.lock().unwrap_or_else(PoisonError::into_inner)
}

/// The relay's loop, to run on a thread of its own.
pub struct Runner {
    tun: File,
    poll: Poll,
    network: Sockets,
    relay: Arc<Mutex<Relay<Sockets>>>,
    commands: Receiver<Command>,
    stopped: Arc<AtomicBool>,
    progress: Arc<Progress>,
}

/// Prepares a relay over a VPN. `tun` must not block: it gives one packet per read.
pub fn prepare(
    tun: File,
    host: Arc<dyn Host>,
    policy: DomainPolicy,
    seed: u64,
) -> io::Result<(Handle, Runner)> {
    let poll = Poll::new()?;
    poll.registry()
        .register(&mut SourceFd(&tun.as_raw_fd()), TUN, Interest::READABLE)?;
    let waker = Waker::new(poll.registry(), WAKER)?;
    let progress = Arc::new(Progress::default());
    let network = Sockets {
        registry: poll.registry().try_clone()?,
        host,
        progress: Arc::clone(&progress),
    };
    let relay = Arc::new(Mutex::new(Relay::new(policy, seed, 0)));
    let (sender, commands) = channel();
    let stopped = Arc::new(AtomicBool::new(false));
    let handle = Handle {
        relay: Arc::clone(&relay),
        commands: sender,
        waker,
        stopped: Arc::clone(&stopped),
        progress: Arc::clone(&progress),
    };
    let runner = Runner {
        tun,
        poll,
        network,
        relay,
        commands,
        stopped,
        progress,
    };
    Ok((handle, runner))
}

impl Runner {
    /// Carries packets until [`Handle::stop`], or until the VPN can't be read.
    pub fn run(mut self) -> io::Result<()> {
        let start = Instant::now();
        let now = || u64::try_from(start.elapsed().as_millis()).unwrap_or(u64::MAX);
        let mut events = Events::with_capacity(256);
        let mut packet = vec![0; MTU];
        // More packets are waiting than one turn took.
        let mut backlog = false;
        loop {
            let delay = if backlog {
                Some(0)
            } else {
                lock(&self.relay).next_tick(now())
            };
            self.progress.now_doing(WAITING);
            Progress::add(&self.progress.turns);
            match self
                .poll
                .poll(&mut events, delay.map(std::time::Duration::from_millis))
            {
                Err(error) if error.kind() != io::ErrorKind::Interrupted => return Err(error),
                _ => {}
            }
            if self.stopped.load(Ordering::Acquire) {
                return Ok(());
            }
            let mut output = Output::default();
            {
                self.progress.now_doing(LOCKING);
                let mut relay = lock(&self.relay);
                self.progress.now_doing(HANDLING);
                for event in &events {
                    let Token(number) = event.token();
                    if number >= FIRST_FLOW {
                        relay.ready(FlowId((number - FIRST_FLOW) as u64));
                    }
                }
                while let Ok(command) = self.commands.try_recv() {
                    let result = match command {
                        Command::Answer(token, answer) => {
                            Progress::add(&self.progress.answers);
                            relay.answer(token, answer.as_deref(), now())
                        }
                        Command::Recheck => relay.recheck(now(), &mut self.network),
                    };
                    merge(&mut output, result);
                }
                backlog = true;
                for _ in 0..BURST {
                    match self.tun.read(&mut packet) {
                        Ok(0) => return Err(io::ErrorKind::UnexpectedEof.into()),
                        Ok(length) => {
                            Progress::add(&self.progress.read);
                            if let Some(read) = packet.get(..length) {
                                merge(&mut output, relay.packet(read, now(), &mut self.network));
                            }
                        }
                        Err(error) if error.kind() == io::ErrorKind::WouldBlock => {
                            backlog = false;
                            break;
                        }
                        Err(error) => return Err(error),
                    }
                }
                merge(&mut output, relay.pump(now()));
            }
            for packet in &output.packets {
                // A packet the VPN can't take is lost, as on any network.
                self.progress.now_doing(WRITING);
                let taken = self.tun.write(packet).is_ok();
                Progress::add(if taken {
                    &self.progress.written
                } else {
                    &self.progress.refused_writes
                });
            }
            // Outside the lock: the host may answer at once.
            for query in output.queries {
                self.progress.now_doing(RESOLVING);
                Progress::add(&self.progress.queries);
                self.network.host.resolve(query);
            }
        }
    }
}

fn merge(into: &mut Output, from: Output) {
    into.packets.extend(from.packets);
    into.queries.extend(from.queries);
}

#[cfg(test)]
mod tests {
    use std::net::{Ipv4Addr, TcpListener};
    use std::os::fd::OwnedFd;
    use std::os::unix::net::UnixDatagram;
    use std::thread;
    use std::time::Duration;

    use super::*;
    use crate::engine::{DEVICE_V4, policy_of};
    use crate::packet::{build_udp, parse_udp};

    struct Open;

    impl Host for Open {
        fn protect(&self, _: RawFd) -> bool {
            true
        }

        fn allowed(&self, _: Protocol, _: SocketAddr, _: SocketAddr) -> bool {
            true
        }

        fn resolve(&self, _: Upstream) {}
    }

    /// A datagram socket pair stands for the VPN. The far end is a real socket on
    /// this machine, reached at an address that is not the loopback one.
    #[test]
    fn carries_a_datagram_to_a_real_socket_and_back() {
        let probe = std::net::UdpSocket::bind((Ipv4Addr::UNSPECIFIED, 0)).unwrap();
        // The address this machine uses towards the outside; nothing is sent.
        probe.connect((Ipv4Addr::new(192, 0, 2, 1), 9)).unwrap();
        let local = probe.local_addr().unwrap().ip();
        drop(TcpListener::bind((local, 0)).unwrap());
        let server = std::net::UdpSocket::bind((local, 0)).unwrap();
        server
            .set_read_timeout(Some(Duration::from_secs(5)))
            .unwrap();

        let (device, vpn) = UnixDatagram::pair().unwrap();
        vpn.set_nonblocking(true).unwrap();
        device
            .set_read_timeout(Some(Duration::from_secs(5)))
            .unwrap();
        let (handle, runner) = prepare(
            File::from(OwnedFd::from(vpn)),
            Arc::new(Open),
            policy_of::<&str>(&[], &[]),
            1,
        )
        .unwrap();
        let thread = thread::spawn(move || runner.run());

        let app = SocketAddr::new(DEVICE_V4.into(), 41000);
        let far = server.local_addr().unwrap();
        device.send(&build_udp(app, far, b"ping").unwrap()).unwrap();
        let mut buffer = [0; 2048];
        let (length, from) = server.recv_from(&mut buffer).unwrap();
        assert_eq!(&buffer[..length], b"ping");
        server.send_to(b"pong", from).unwrap();
        let length = device.recv(&mut buffer).unwrap();
        let answer = parse_udp(&buffer[..length]).unwrap();
        assert_eq!((answer.source, answer.destination), (far, app));
        assert_eq!(answer.payload, b"pong");

        handle.stop();
        thread.join().unwrap().unwrap();
    }
}
