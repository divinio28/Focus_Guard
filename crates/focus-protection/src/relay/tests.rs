//! The relay between a simulated application and a simulated network.

use std::cell::RefCell;
use std::collections::VecDeque;
use std::net::Ipv6Addr;
use std::rc::Rc;

use smoltcp::iface::{Config, Interface, SocketHandle, SocketSet};
use smoltcp::socket::tcp::{Socket, SocketBuffer, State};
use smoltcp::wire::{HardwareAddress, IpAddress, IpCidr};

use super::*;
use crate::engine::{DEVICE_V4, DEVICE_V6, policy_of};

#[derive(Default)]
struct Far {
    connected: bool,
    refused: bool,
    /// What the far end will say, and whether it then closes.
    to_read: VecDeque<u8>,
    closes: bool,
    received: Vec<u8>,
    shut: bool,
    datagrams: VecDeque<Vec<u8>>,
    sent: Vec<Vec<u8>>,
}

#[derive(Clone, Default)]
struct End(Rc<RefCell<Far>>);

fn would_block<T>() -> io::Result<T> {
    Err(io::ErrorKind::WouldBlock.into())
}

impl Stream for End {
    fn connected(&mut self) -> io::Result<bool> {
        let far = self.0.borrow();
        if far.refused {
            Err(io::ErrorKind::ConnectionRefused.into())
        } else {
            Ok(far.connected)
        }
    }

    fn read(&mut self, buffer: &mut [u8]) -> io::Result<usize> {
        let mut far = self.0.borrow_mut();
        if far.to_read.is_empty() {
            return if far.closes { Ok(0) } else { would_block() };
        }
        let length = buffer.len().min(far.to_read.len());
        for (to, from) in buffer.iter_mut().zip(far.to_read.drain(..length)) {
            *to = from;
        }
        Ok(length)
    }

    fn write(&mut self, data: &[u8]) -> io::Result<usize> {
        self.0.borrow_mut().received.extend_from_slice(data);
        Ok(data.len())
    }

    fn shutdown(&mut self) {
        self.0.borrow_mut().shut = true;
    }
}

impl Datagrams for End {
    fn send(&mut self, data: &[u8]) -> io::Result<()> {
        self.0.borrow_mut().sent.push(data.to_vec());
        Ok(())
    }

    fn receive(&mut self, buffer: &mut [u8]) -> io::Result<usize> {
        let Some(datagram) = self.0.borrow_mut().datagrams.pop_front() else {
            return would_block();
        };
        buffer[..datagram.len()].copy_from_slice(&datagram);
        Ok(datagram.len())
    }
}

#[derive(Default)]
struct Mock {
    cut_port: Option<u16>,
    opened: Vec<(FlowId, SocketAddr, End)>,
}

impl Mock {
    fn open(&mut self, id: FlowId, destination: SocketAddr) -> io::Result<End> {
        let end = End::default();
        self.opened.push((id, destination, end.clone()));
        Ok(end)
    }
}

impl Network for Mock {
    type Tcp = End;
    type Udp = End;

    fn allowed(&mut self, _: Protocol, source: SocketAddr, _: SocketAddr) -> bool {
        Some(source.port()) != self.cut_port
    }

    fn connect(&mut self, id: FlowId, destination: SocketAddr) -> io::Result<End> {
        self.open(id, destination)
    }

    fn udp(&mut self, id: FlowId, destination: SocketAddr) -> io::Result<End> {
        self.open(id, destination)
    }

    fn ping(&mut self, id: FlowId, destination: IpAddr) -> io::Result<End> {
        self.open(id, SocketAddr::new(destination, 0))
    }
}

/// An application's TCP connection, on the other side of the VPN.
struct App {
    interface: Interface,
    sockets: SocketSet<'static>,
    handle: SocketHandle,
    queues: Queues,
}

impl App {
    fn connecting_to(destination: SocketAddr, port: u16) -> Self {
        let mut queues = Queues::new(MTU);
        let mut interface =
            Interface::new(Config::new(HardwareAddress::Ip), &mut queues, instant(0));
        interface.update_ip_addrs(|addresses| {
            addresses
                .push(IpCidr::new(IpAddress::Ipv4(DEVICE_V4), 32))
                .unwrap();
            addresses
                .push(IpCidr::new(IpAddress::Ipv6(DEVICE_V6), 128))
                .unwrap();
        });
        let routes = interface.routes_mut();
        routes.add_default_ipv4_route(DEVICE_V4).unwrap();
        routes.add_default_ipv6_route(DEVICE_V6).unwrap();
        let mut sockets = SocketSet::new(Vec::new());
        let mut socket = Socket::new(
            SocketBuffer::new(vec![0; 8192]),
            SocketBuffer::new(vec![0; 8192]),
        );
        socket
            .connect(
                interface.context(),
                (IpAddress::from(destination.ip()), destination.port()),
                port,
            )
            .unwrap();
        let handle = sockets.add(socket);
        Self {
            interface,
            sockets,
            handle,
            queues,
        }
    }

    fn socket(&mut self) -> &mut Socket<'static> {
        self.sockets.get_mut(self.handle)
    }

    /// Exchanges packets with the relay until both are quiet.
    fn talk(&mut self, relay: &mut Relay<Mock>, network: &mut Mock, now: &mut u64) {
        for _ in 0..50 {
            *now += 10;
            self.interface
                .poll(instant(*now), &mut self.queues, &mut self.sockets);
            let outgoing: Vec<_> = self.queues.outgoing.drain(..).collect();
            for packet in outgoing {
                let output = relay.packet(&packet, *now, network);
                self.queues.incoming.extend(output.packets);
            }
            for (id, _, _) in &network.opened {
                relay.ready(*id);
            }
            let output = relay.pump(*now);
            self.queues.incoming.extend(output.packets);
        }
    }
}

fn web(v6: bool) -> SocketAddr {
    if v6 {
        SocketAddr::new(Ipv6Addr::new(0x2001, 0xdb8, 0, 0, 0, 0, 0, 1).into(), 443)
    } else {
        "93.184.215.14:443".parse().unwrap()
    }
}

fn relay() -> Relay<Mock> {
    Relay::new(policy_of(&["blocked.com"], &[]), 3, 0)
}

#[test]
fn carries_a_connection_both_ways_on_both_families() {
    for v6 in [false, true] {
        let (mut relay, mut network, mut now) = (relay(), Mock::default(), 0);
        let mut app = App::connecting_to(web(v6), 50000);
        app.talk(&mut relay, &mut network, &mut now);
        // Not established until the far end is.
        assert_eq!(app.socket().state(), State::SynSent);
        let (_, destination, far) = network.opened[0].clone();
        assert_eq!(destination, web(v6));

        far.0.borrow_mut().connected = true;
        app.talk(&mut relay, &mut network, &mut now);
        assert_eq!(app.socket().state(), State::Established, "v6: {v6}");

        app.socket().send_slice(b"request").unwrap();
        far.0.borrow_mut().to_read.extend(vec![7; 100_000]);
        let mut received = Vec::new();
        for _ in 0..40 {
            app.talk(&mut relay, &mut network, &mut now);
            while app.socket().can_recv() {
                app.socket()
                    .recv(|data| {
                        received.extend_from_slice(data);
                        (data.len(), ())
                    })
                    .unwrap();
            }
        }
        assert_eq!(far.0.borrow().received, b"request");
        assert_eq!(received, vec![7; 100_000]);

        // Each side closes in turn.
        app.socket().close();
        app.talk(&mut relay, &mut network, &mut now);
        assert!(far.0.borrow().shut);
        far.0.borrow_mut().closes = true;
        app.talk(&mut relay, &mut network, &mut now);
        assert!(!app.socket().may_recv());
        assert_eq!(relay.flows(), 0);
    }
}

#[test]
fn refuses_a_cut_application_and_an_unreachable_far_end() {
    let (mut relay, mut network, mut now) = (relay(), Mock::default(), 0);
    network.cut_port = Some(50001);
    let mut app = App::connecting_to(web(false), 50001);
    app.talk(&mut relay, &mut network, &mut now);
    assert_eq!(app.socket().state(), State::Closed);
    assert!(network.opened.is_empty());

    let mut app = App::connecting_to(web(false), 50002);
    app.talk(&mut relay, &mut network, &mut now);
    network.opened[0].2.0.borrow_mut().refused = true;
    app.talk(&mut relay, &mut network, &mut now);
    assert_eq!(app.socket().state(), State::Closed);
    assert_eq!(relay.flows(), 0);
}

#[test]
fn cuts_the_connections_already_open() {
    let (mut relay, mut network, mut now) = (relay(), Mock::default(), 0);
    let mut app = App::connecting_to(web(false), 50003);
    app.talk(&mut relay, &mut network, &mut now);
    network.opened[0].2.0.borrow_mut().connected = true;
    app.talk(&mut relay, &mut network, &mut now);
    assert_eq!(app.socket().state(), State::Established);

    network.cut_port = Some(50003);
    let output = relay.recheck(now, &mut network);
    app.queues.incoming.extend(output.packets);
    app.talk(&mut relay, &mut network, &mut now);
    assert_eq!(app.socket().state(), State::Closed);
    assert_eq!(relay.flows(), 0);
}

#[test]
fn passes_datagrams_and_forgets_quiet_exchanges() {
    for v6 in [false, true] {
        let (mut relay, mut network) = (relay(), Mock::default());
        let device: IpAddr = if v6 {
            DEVICE_V6.into()
        } else {
            DEVICE_V4.into()
        };
        let app = SocketAddr::new(device, 41000);
        let packet = build_udp(app, web(v6), b"quic").unwrap();
        relay.packet(&packet, 0, &mut network);
        let far = network.opened[0].2.clone();
        assert_eq!(far.0.borrow().sent, [b"quic".to_vec()]);

        far.0.borrow_mut().datagrams.push_back(b"reply".to_vec());
        relay.ready(network.opened[0].0);
        let output = relay.pump(5);
        let answer = parse_udp(&output.packets[0]).unwrap();
        assert_eq!(
            (answer.source, answer.destination, answer.payload),
            (web(v6), app, &b"reply"[..])
        );

        relay.pump(UDP_IDLE_MS + 10);
        assert_eq!(relay.flows(), 0);
    }
}

#[test]
fn passes_pings_with_the_identifier_of_the_application() {
    for v6 in [false, true] {
        let (mut relay, mut network) = (relay(), Mock::default());
        let (device, far_ip, request, reply, level): (IpAddr, IpAddr, u8, u8, u8) = if v6 {
            (DEVICE_V6.into(), web(true).ip(), 128, 129, 58)
        } else {
            (DEVICE_V4.into(), web(false).ip(), 8, 0, 1)
        };
        let echo = [request, 0, 0, 0, 0x12, 0x34, 0, 1, b'h', b'i'];
        let packet = build_icmp(device, far_ip, &echo).unwrap();
        relay.packet(&packet, 0, &mut network);
        let far = network.opened[0].2.clone();
        assert_eq!(far.0.borrow().sent.len(), 1);

        // The kernel answers with an identifier of its own.
        far.0
            .borrow_mut()
            .datagrams
            .push_back(vec![reply, 0, 0, 0, 0xab, 0xcd, 0, 1, b'h', b'i']);
        relay.ready(network.opened[0].0);
        let output = relay.pump(5);
        let header = Header::read(&output.packets[0]).unwrap();
        assert_eq!((header.source, header.destination), (far_ip, device));
        assert_eq!(header.protocol, level);
        assert_eq!(&header.payload[4..6], &[0x12, 0x34]);
    }
}

#[test]
fn keeps_filtering_lookups() {
    let (mut relay, mut network) = (relay(), Mock::default());
    let app = SocketAddr::new(DEVICE_V4.into(), 40000);
    let server = SocketAddr::new(SERVER_V4.into(), 53);
    let mut query = vec![0, 1, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0];
    query.extend_from_slice(b"\x07blocked\x03com\x00\x00\x01\x00\x01");
    let output = relay.packet(&build_udp(app, server, &query).unwrap(), 0, &mut network);
    assert!(output.queries.is_empty());
    assert_eq!(parse_udp(&output.packets[0]).unwrap().payload[3] & 0x0f, 3);
    assert!(network.opened.is_empty());
}
