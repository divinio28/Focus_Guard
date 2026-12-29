//! Reads and writes the IPv4 and IPv6 packets that carry DNS over UDP.
//!
//! Incoming checksums are not verified: the packets come from the device itself.
//! Fragments and IPv6 extension headers are not handled, and such a packet is
//! ignored.

use std::net::{IpAddr, Ipv4Addr, Ipv6Addr, SocketAddr};

const UDP: u8 = 17;
const IPV4_HEADER: usize = 20;
const IPV6_HEADER: usize = 40;
const UDP_HEADER: usize = 8;
const HOPS: u8 = 64;

/// A UDP datagram found in an IP packet.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Datagram<'a> {
    /// Who sent it.
    pub source: SocketAddr,
    /// Who it is for.
    pub destination: SocketAddr,
    /// Its content.
    pub payload: &'a [u8],
}

/// Reads an IPv4 or IPv6 packet, or `None` if it is not a whole UDP datagram.
pub fn parse_udp(packet: &[u8]) -> Option<Datagram<'_>> {
    let (source, destination, udp) = match packet.first()? >> 4 {
        4 => ipv4(packet)?,
        6 => ipv6(packet)?,
        _ => return None,
    };
    let (&[s0, s1, d0, d1, l0, l1, _, _], _) = udp.split_first_chunk::<UDP_HEADER>()?;
    let length = usize::from(u16::from_be_bytes([l0, l1]));
    Some(Datagram {
        source: SocketAddr::new(source, u16::from_be_bytes([s0, s1])),
        destination: SocketAddr::new(destination, u16::from_be_bytes([d0, d1])),
        payload: udp.get(UDP_HEADER..length)?,
    })
}

fn ipv4(packet: &[u8]) -> Option<(IpAddr, IpAddr, &[u8])> {
    let header = packet.first_chunk::<IPV4_HEADER>()?;
    let header_length = usize::from(header[0] & 0x0f) * 4;
    let total_length = usize::from(u16::from_be_bytes([header[2], header[3]]));
    // "More fragments" or a fragment offset.
    let fragment = u16::from_be_bytes([header[6], header[7]]) & 0x3fff != 0;
    if header_length < IPV4_HEADER || header[9] != UDP || fragment {
        return None;
    }
    let source = Ipv4Addr::from(*header[12..].first_chunk::<4>()?);
    let destination = Ipv4Addr::from(*header[16..].first_chunk::<4>()?);
    let udp = packet.get(header_length..total_length)?;
    Some((source.into(), destination.into(), udp))
}

fn ipv6(packet: &[u8]) -> Option<(IpAddr, IpAddr, &[u8])> {
    let header = packet.first_chunk::<IPV6_HEADER>()?;
    if header[6] != UDP {
        return None;
    }
    let length = usize::from(u16::from_be_bytes([header[4], header[5]]));
    let source = Ipv6Addr::from(*header[8..].first_chunk::<16>()?);
    let destination = Ipv6Addr::from(*header[24..].first_chunk::<16>()?);
    let udp = packet.get(IPV6_HEADER..IPV6_HEADER + length)?;
    Some((source.into(), destination.into(), udp))
}

/// Writes a UDP packet.
///
/// `None` if the addresses are not of the same family or the payload does not
/// fit in one packet.
pub fn build_udp(source: SocketAddr, destination: SocketAddr, payload: &[u8]) -> Option<Vec<u8>> {
    let udp_length = u16::try_from(UDP_HEADER + payload.len()).ok()?;
    let mut udp = Vec::with_capacity(usize::from(udp_length));
    udp.extend_from_slice(&source.port().to_be_bytes());
    udp.extend_from_slice(&destination.port().to_be_bytes());
    udp.extend_from_slice(&udp_length.to_be_bytes());
    udp.extend_from_slice(&[0, 0]);
    udp.extend_from_slice(payload);

    let (mut packet, pseudo_header) = match (source.ip(), destination.ip()) {
        (IpAddr::V4(from), IpAddr::V4(to)) => {
            let total = u16::try_from(IPV4_HEADER).ok()?.checked_add(udp_length)?;
            let mut header = Vec::with_capacity(usize::from(total));
            header.extend_from_slice(&[0x45, 0]);
            header.extend_from_slice(&total.to_be_bytes());
            header.extend_from_slice(&[0, 0, 0x40, 0, HOPS, UDP, 0, 0]);
            header.extend_from_slice(&from.octets());
            header.extend_from_slice(&to.octets());
            let sum = checksum(&[&header]);
            header[10..12].copy_from_slice(&sum.to_be_bytes());
            let pseudo = [&from.octets()[..], &to.octets()].concat();
            (header, pseudo)
        }
        (IpAddr::V6(from), IpAddr::V6(to)) => {
            let mut header = Vec::with_capacity(IPV6_HEADER + usize::from(udp_length));
            header.extend_from_slice(&[0x60, 0, 0, 0]);
            header.extend_from_slice(&udp_length.to_be_bytes());
            header.extend_from_slice(&[UDP, HOPS]);
            header.extend_from_slice(&from.octets());
            header.extend_from_slice(&to.octets());
            let pseudo = [&from.octets()[..], &to.octets()].concat();
            (header, pseudo)
        }
        _ => return None,
    };

    // The UDP checksum also covers the addresses, the protocol and the length.
    let [high, low] = udp_length.to_be_bytes();
    let sum = match checksum(&[&pseudo_header, &[0, UDP, high, low], &udp]) {
        0 => 0xffff, // Zero means "no checksum".
        sum => sum,
    };
    udp[6..8].copy_from_slice(&sum.to_be_bytes());
    packet.append(&mut udp);
    Some(packet)
}

/// Wraps an ICMP or ICMPv6 message in an IP packet, computing its checksum.
///
/// `None` if the addresses are not of the same family or the message is too short
/// or too long.
pub(crate) fn build_icmp(source: IpAddr, destination: IpAddr, message: &[u8]) -> Option<Vec<u8>> {
    let mut message = message.to_vec();
    message.get_mut(2..4)?.fill(0);
    let length = u16::try_from(message.len()).ok()?;
    let mut packet = Vec::with_capacity(IPV6_HEADER + message.len());
    let sum = match (source, destination) {
        (IpAddr::V4(from), IpAddr::V4(to)) => {
            let total = u16::try_from(IPV4_HEADER).ok()?.checked_add(length)?;
            packet.extend_from_slice(&[0x45, 0]);
            packet.extend_from_slice(&total.to_be_bytes());
            packet.extend_from_slice(&[0, 0, 0x40, 0, HOPS, 1, 0, 0]);
            packet.extend_from_slice(&from.octets());
            packet.extend_from_slice(&to.octets());
            let header = checksum(&[&packet]);
            packet[10..12].copy_from_slice(&header.to_be_bytes());
            checksum(&[&message])
        }
        (IpAddr::V6(from), IpAddr::V6(to)) => {
            packet.extend_from_slice(&[0x60, 0, 0, 0]);
            packet.extend_from_slice(&length.to_be_bytes());
            packet.extend_from_slice(&[58, HOPS]);
            packet.extend_from_slice(&from.octets());
            packet.extend_from_slice(&to.octets());
            let [high, low] = length.to_be_bytes();
            checksum(&[&from.octets(), &to.octets(), &[high, low, 0, 58], &message])
        }
        _ => return None,
    };
    message[2..4].copy_from_slice(&sum.to_be_bytes());
    packet.append(&mut message);
    Some(packet)
}

/// The Internet checksum (RFC 1071). Every part but the last has an even length.
fn checksum(parts: &[&[u8]]) -> u16 {
    let mut sum: u64 = parts
        .iter()
        .flat_map(|part| part.chunks(2))
        .map(|word| {
            let low = word.get(1).copied().unwrap_or(0);
            u64::from(u16::from_be_bytes([word[0], low]))
        })
        .sum();
    while sum > 0xffff {
        sum = (sum & 0xffff) + (sum >> 16);
    }
    // The loop above left 16 bits.
    !u16::try_from(sum).unwrap_or(u16::MAX)
}

#[cfg(test)]
mod tests {
    use proptest::prelude::*;

    use super::*;

    fn address(text: &str) -> SocketAddr {
        text.parse().unwrap()
    }

    const PAIRS: [(&str, &str); 2] = [
        ("10.111.0.1:40000", "10.111.0.2:53"),
        ("[fd00::1]:40000", "[fd00::2]:53"),
    ];

    #[test]
    fn matches_a_known_ipv4_packet() {
        let packet = build_udp(address(PAIRS[0].0), address(PAIRS[0].1), b"hi").unwrap();
        assert_eq!(
            packet,
            [
                0x45, 0, 0, 30, 0, 0, 0x40, 0, 64, 17, 0x25, 0xef, 10, 111, 0, 1, 10, 111, 0, 2,
                0x9c, 0x40, 0, 53, 0, 10, 0xe6, 0x1a, b'h', b'i',
            ]
        );
    }

    #[test]
    fn reads_back_what_it_writes_with_valid_checksums() {
        for (from, to) in PAIRS {
            for payload in [&b""[..], b"a", b"odd", b"even"] {
                let packet = build_udp(address(from), address(to), payload).unwrap();
                let expected = Datagram {
                    source: address(from),
                    destination: address(to),
                    payload,
                };
                assert_eq!(parse_udp(&packet), Some(expected));

                // A correct checksum makes the sum of everything it covers zero.
                let v4 = packet[0] >> 4 == 4;
                let start = if v4 { IPV4_HEADER } else { IPV6_HEADER };
                let addresses = if v4 { &packet[12..20] } else { &packet[8..40] };
                let udp = &packet[start..];
                let length = u16::try_from(udp.len()).unwrap().to_be_bytes();
                assert_eq!(
                    checksum(&[addresses, &[0, UDP, length[0], length[1]], udp]),
                    0
                );
                if v4 {
                    assert_eq!(checksum(&[&packet[..IPV4_HEADER]]), 0);
                }
            }
        }
    }

    #[test]
    fn refuses_what_it_cannot_carry() {
        let v4 = address(PAIRS[0].0);
        assert_eq!(build_udp(v4, address(PAIRS[1].1), b""), None);
        assert_eq!(build_udp(v4, v4, &vec![0; 65536 - UDP_HEADER]), None);
        assert_eq!(build_udp(v4, v4, &vec![0; 65535 - UDP_HEADER]), None);
    }

    #[test]
    fn ignores_damaged_packets() {
        for (from, to) in PAIRS {
            let good = build_udp(address(from), address(to), b"payload").unwrap();
            for length in 0..good.len() {
                assert_eq!(parse_udp(&good[..length]), None, "cut at {length}");
            }
        }
        let good = build_udp(address(PAIRS[0].0), address(PAIRS[0].1), b"x").unwrap();
        let altered = |at: usize, value: u8| {
            let mut packet = good.clone();
            packet[at] = value;
            packet
        };
        for (at, value) in [
            (0, 0x55), // Unknown version.
            (0, 0x44), // Header shorter than allowed.
            (0, 0x4f), // Header longer than the packet.
            (6, 0x20), // First fragment.
            (7, 1),    // Later fragment.
            (9, 6),    // TCP.
            (25, 7),   // UDP length below its header.
            (25, 200), // UDP length beyond the packet.
        ] {
            assert_eq!(parse_udp(&altered(at, value)), None, "byte {at} = {value}");
        }
    }

    proptest! {
        #![proptest_config(ProptestConfig::with_cases(4096))]

        #[test]
        fn arbitrary_packets_never_panic(
            version in prop_oneof![Just(0x45u8), Just(0x60u8), any::<u8>()],
            rest in prop::collection::vec(any::<u8>(), 0..100),
        ) {
            let _ = parse_udp(&[&[version][..], &rest].concat());
        }
    }
}
