use smoltcp::iface::{Config, Interface, SocketSet};
use smoltcp::socket::tcp::{Socket, SocketBuffer, State};
use smoltcp::time::Instant;
use smoltcp::wire::{HardwareAddress, IpAddress, IpCidr};

use proptest::prelude::*;

use super::tcp::Queues;
use super::*;
use crate::dns::TcpMessages;

fn engine() -> Engine {
    Engine::new(policy_of(&["blocked.com"], &[]), 7, 0)
}

fn query(name: &str, id: u8) -> Vec<u8> {
    let mut message = vec![0, id, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0];
    for label in name.split('.') {
        message.push(u8::try_from(label.len()).unwrap());
        message.extend_from_slice(label.as_bytes());
    }
    message.extend_from_slice(&[0, 0, 1, 0, 1]);
    message
}

/// What the network would say: the query, marked as a response.
fn response_to(query: &[u8]) -> Vec<u8> {
    let mut response = query.to_vec();
    response[2] |= 0x80;
    response
}

fn udp_addresses(v6: bool) -> (SocketAddr, SocketAddr) {
    if v6 {
        (
            SocketAddr::new(DEVICE_V6.into(), 40000),
            SocketAddr::new(SERVER_V6.into(), DNS_PORT),
        )
    } else {
        (
            SocketAddr::new(DEVICE_V4.into(), 40000),
            SocketAddr::new(SERVER_V4.into(), DNS_PORT),
        )
    }
}

#[test]
fn answers_and_forwards_over_udp_on_both_families() {
    for v6 in [false, true] {
        let (app, server) = udp_addresses(v6);
        let mut engine = engine();

        let blocked = build_udp(app, server, &query("blocked.com", 1)).unwrap();
        let output = engine.packet(&blocked, 0);
        assert!(output.queries.is_empty());
        let answer = parse_udp(&output.packets[0]).unwrap();
        assert_eq!((answer.source, answer.destination), (server, app));
        assert_eq!(answer.payload[3] & 0x0f, 3);

        let asked = query("example.com", 2);
        let output = engine.packet(&build_udp(app, server, &asked).unwrap(), 0);
        assert!(output.packets.is_empty());
        let upstream = &output.queries[0];
        assert_eq!((&upstream.message, upstream.tcp), (&asked, false));

        let response = response_to(&asked);
        let output = engine.answer(upstream.token, Some(&response), 0);
        assert_eq!(parse_udp(&output.packets[0]).unwrap().payload, response);
        // A token works once.
        assert_eq!(
            engine.answer(upstream.token, Some(&response), 0),
            Output::default()
        );
    }
}

#[test]
fn remembers_the_witness_it_refused() {
    let (app, server) = udp_addresses(false);
    let mut engine = Engine::new(policy_of(&[], &["focus-guard-witness.test"]), 7, 0);
    let name = "a1b2.focus-guard-witness.test";
    assert!(!engine.saw_witness(name));
    let packet = build_udp(app, server, &query("A1B2.Focus-Guard-Witness.test", 1)).unwrap();
    let output = engine.packet(&packet, 0);
    assert!(output.queries.is_empty());
    assert_eq!(parse_udp(&output.packets[0]).unwrap().payload[3] & 0x0f, 3);
    assert!(engine.saw_witness(name));
    assert!(!engine.saw_witness("other.focus-guard-witness.test"));
}

#[test]
fn a_missing_or_foreign_answer_is_a_server_failure() {
    let (app, server) = udp_addresses(false);
    let asked = query("example.com", 2);
    let foreign = response_to(&query("example.com", 3));
    for answer in [None, Some(&b"short"[..]), Some(&foreign), Some(&asked)] {
        let mut engine = engine();
        let output = engine.packet(&build_udp(app, server, &asked).unwrap(), 0);
        let output = engine.answer(output.queries[0].token, answer, 0);
        let reply = parse_udp(&output.packets[0]).unwrap().payload;
        assert_eq!(reply[3] & 0x0f, 2, "{answer:?}");
        assert_eq!(reply[12..], asked[12..]);
    }
}

#[test]
fn ignores_what_is_not_dns_for_the_server() {
    let (app, server) = udp_addresses(false);
    let message = query("blocked.com", 1);
    for destination in [
        SocketAddr::new(server.ip(), 123),
        "8.8.8.8:53".parse().unwrap(),
    ] {
        let packet = build_udp(app, destination, &message).unwrap();
        assert_eq!(engine().packet(&packet, 0), Output::default());
    }
}

#[test]
fn forgets_the_oldest_query_when_too_many_wait() {
    let (app, server) = udp_addresses(false);
    let mut engine = engine();
    let packet = build_udp(app, server, &query("example.com", 1)).unwrap();
    let tokens: Vec<_> = (0..=MAX_PENDING)
        .map(|_| engine.packet(&packet, 0).queries[0].token)
        .collect();
    assert_eq!(engine.answer(tokens[0], None, 0), Output::default());
    assert_eq!(engine.answer(tokens[1], None, 0).packets.len(), 1);
}

/// An app's TCP stack, talking to the engine.
struct App {
    interface: Interface,
    device: Queues,
    sockets: SocketSet<'static>,
    now: u64,
    queries: Vec<Upstream>,
}

impl App {
    fn new() -> Self {
        let mut device = Queues::default();
        let mut interface = Interface::new(
            Config::new(HardwareAddress::Ip),
            &mut device,
            Instant::from_millis(0),
        );
        interface.update_ip_addrs(|addresses| {
            addresses
                .push(IpCidr::new(IpAddress::Ipv4(DEVICE_V4), 32))
                .unwrap();
            addresses
                .push(IpCidr::new(IpAddress::Ipv6(DEVICE_V6), 128))
                .unwrap();
        });
        let routes = interface.routes_mut();
        routes.add_default_ipv4_route(SERVER_V4).unwrap();
        routes.add_default_ipv6_route(SERVER_V6).unwrap();
        Self {
            interface,
            device,
            sockets: SocketSet::new(Vec::new()),
            now: 0,
            queries: Vec::new(),
        }
    }

    fn connect(&mut self, server: IpAddress, port: u16) -> smoltcp::iface::SocketHandle {
        let handle = self.sockets.add(Socket::new(
            SocketBuffer::new(vec![0; 16384]),
            SocketBuffer::new(vec![0; 16384]),
        ));
        self.sockets
            .get_mut::<Socket>(handle)
            .connect(self.interface.context(), (server, DNS_PORT), port)
            .unwrap();
        handle
    }

    fn poll(&mut self) {
        let at = Instant::from_millis(i64::try_from(self.now).unwrap());
        self.interface.poll(at, &mut self.device, &mut self.sockets);
    }

    /// Carries packets both ways for a while.
    fn run(&mut self, engine: &mut Engine) {
        for _ in 0..200 {
            self.now += 5;
            self.poll();
            let sent: Vec<_> = self.device.outgoing.drain(..).collect();
            let mut outputs: Vec<_> = sent.iter().map(|p| engine.packet(p, self.now)).collect();
            outputs.push(engine.tick(self.now));
            for output in outputs {
                self.queries.extend(output.queries);
                self.device.incoming.extend(output.packets);
            }
        }
    }

    fn receive(
        &mut self,
        handle: smoltcp::iface::SocketHandle,
        into: &mut TcpMessages,
    ) -> Vec<Vec<u8>> {
        let socket = self.sockets.get_mut::<Socket>(handle);
        while socket.can_recv() {
            socket
                .recv(|bytes| {
                    into.push(bytes);
                    (bytes.len(), ())
                })
                .unwrap();
        }
        std::iter::from_fn(|| into.next_message()).collect()
    }

    fn send(&mut self, handle: smoltcp::iface::SocketHandle, message: &[u8]) {
        let framed = TcpMessages::frame(message).unwrap();
        let sent = self
            .sockets
            .get_mut::<Socket>(handle)
            .send_slice(&framed)
            .unwrap();
        assert_eq!(sent, framed.len());
    }
}

#[test]
fn answers_over_tcp_on_both_families() {
    for server in [IpAddress::Ipv4(SERVER_V4), IpAddress::Ipv6(SERVER_V6)] {
        let mut engine = engine();
        let mut app = App::new();
        let mut stream = TcpMessages::default();
        let handle = app.connect(server, 41000);
        app.run(&mut engine);

        app.send(handle, &query("blocked.com", 1));
        app.run(&mut engine);
        let answers = app.receive(handle, &mut stream);
        assert_eq!(answers[0][3] & 0x0f, 3, "{server}");

        app.send(handle, &query("example.com", 2));
        app.run(&mut engine);
        let upstream = app.queries.pop().unwrap();
        assert!(upstream.tcp);
        // A long answer, sent in several segments.
        let mut response = response_to(&upstream.message);
        response.resize(20_000, 0xab);
        let output = engine.answer(upstream.token, Some(&response), app.now);
        app.device.incoming.extend(output.packets);
        let mut answers = Vec::new();
        for _ in 0..10 {
            app.run(&mut engine);
            answers.extend(app.receive(handle, &mut stream));
        }
        assert_eq!(answers, [response]);
    }
}

#[test]
fn closes_finished_and_idle_connections_and_serves_the_next() {
    let mut engine = engine();
    let mut app = App::new();
    // More connections in a row than are served at once.
    for port in 42000..42030 {
        let mut stream = TcpMessages::default();
        let handle = app.connect(IpAddress::Ipv4(SERVER_V4), port);
        app.run(&mut engine);
        app.send(handle, &query("blocked.com", 1));
        app.run(&mut engine);
        assert_eq!(
            app.receive(handle, &mut stream).len(),
            1,
            "connection {port}"
        );
        app.sockets.get_mut::<Socket>(handle).close();
        app.run(&mut engine);
        app.sockets.remove(handle);
    }

    // Connections that say nothing are cut, so they cannot hold every place.
    let idle: Vec<_> = (43000..43008)
        .map(|port| app.connect(IpAddress::Ipv4(SERVER_V4), port))
        .collect();
    app.run(&mut engine);
    assert!(engine.next_tick(app.now).is_some());
    app.now += 20_000;
    app.run(&mut engine);
    for handle in idle {
        assert_eq!(app.sockets.get::<Socket>(handle).state(), State::Closed);
    }
    assert_eq!(engine.next_tick(app.now), None);
}

#[test]
fn refuses_other_tcp_ports() {
    let mut engine = engine();
    let mut app = App::new();
    let handle = app.sockets.add(Socket::new(
        SocketBuffer::new(vec![0; 1024]),
        SocketBuffer::new(vec![0; 1024]),
    ));
    // DNS over TLS, which Android tries on its own.
    app.sockets
        .get_mut::<Socket>(handle)
        .connect(
            app.interface.context(),
            (IpAddress::Ipv4(SERVER_V4), 853),
            44000,
        )
        .unwrap();
    app.run(&mut engine);
    assert_eq!(app.sockets.get::<Socket>(handle).state(), State::Closed);
}

proptest! {
    #[test]
    fn arbitrary_packets_never_panic(
        packets in prop::collection::vec(prop::collection::vec(any::<u8>(), 0..120), 0..20),
        version in prop_oneof![Just(0x45u8), Just(0x60u8)],
    ) {
        let mut engine = engine();
        for (now, mut packet) in packets.into_iter().enumerate() {
            if let Some(first) = packet.first_mut() {
                *first = version;
            }
            let _ = engine.packet(&packet, u64::try_from(now).unwrap());
        }
        let _ = engine.tick(60_000);
    }
}
