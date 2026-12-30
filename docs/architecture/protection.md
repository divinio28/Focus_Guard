# Protection: study and design

Site blocking and per-app network cut. The study was done in December 2026 with a throwaway prototype on an Android 14 emulator. The prototype is not part of the repository.

Built so far: blocking the user's own sites through the local VPN, with exceptions. The rest of this page also covers what is still to come.

## Design

One local `VpnService`, whose rules are decided in Rust.

| Situation | What goes through the VPN |
| --- | --- |
| Sites only | DNS requests |
| Apps cut (put off) | All traffic, through a packet forwarder |

Android applies its per-app lists to a whole VPN, so filtering sites for every app while cutting a few apps needs a forwarder. Whether to build it, and with which library, will be decided after the adult list is in, from measurements on a real phone. Until then, the DNS engine must stay independent of how packets arrive: it takes a DNS message and returns either an answer or "forward it", so that both routes can call it.

## The DNS engine

It works on bytes and knows no server address.

| Message from an app | Result |
| --- | --- |
| Query for a blocked name | `NXDOMAIN`, for every record type |
| Query for `use-application-dns.net` | `NXDOMAIN` |
| Any other readable query | Forwarded unchanged |
| Query that cannot be read | Error answer, never forwarded |
| Not a query | Ignored |

A name whose first labels are unusual, such as `two words.blocked.com`, is judged on its longest valid parent.

`NXDOMAIN` for the canary is what makes Firefox leave its encrypted DNS off, according to [Mozilla](https://support.mozilla.org/kb/canary-domain-use-application-dnsnet). It has no effect on someone who turned encrypted DNS on themselves.

`packet` reads and writes UDP over IPv4 and IPv6. `TcpMessages` splits a TCP stream into DNS messages.

**TCP.** The DNS server of a VPN receives raw packets, and Android retries over TCP when an answer is truncated. `smoltcp` (0BSD) handles the segments, for port 53 only: eight connections at once, closed after ten seconds without an exchange. On an Android 14 emulator, queries sent with `nc` to the IPv4 and IPv6 addresses were answered, blocked or forwarded, including two in one stream.

`engine::Engine` puts this together. It takes packets and returns packets to write and queries to forward; Kotlin owns the VPN and the sockets.

Both parsers have property tests, and fuzz targets in `crates/focus-protection/fuzz`:

```sh
cd crates/focus-protection
cargo +nightly fuzz run engine
cargo +nightly fuzz run traffic
cargo +nightly fuzz run list
```

On Windows, the folder of `clang_rt.asan_dynamic-x86_64.dll`, from the Visual Studio build tools, must be on `PATH`. CI does not run them.

## What the prototype showed

- A blocked domain and its subdomains stop resolving; others still do.
- With a forwarder, filtering and cutting one app work together, for TCP and UDP.
- Connections opened before the VPN is set up are destroyed, for every app, each time the VPN is reconfigured.
- Filtering survived switching between Wi-Fi and mobile data, and airplane mode.
- Launchable apps can be listed with a `<queries>` element, without `QUERY_ALL_PACKAGES`.
- Throughput was unchanged with DNS only, and about 30% lower through the forwarder. This is an emulator figure.
- Per-app cut needs `getConnectionOwnerUid`, added in Android 10. Site filtering does not.

Not tested: a real phone, battery use, other Android versions, IPv6, DNS over TCP, a full browser's encrypted DNS, HTTP/3, long runs, and malformed packets against the forwarder.

## Limits

| Situation | Effect | Can the app tell? |
| --- | --- | --- |
| Strict private DNS, DNS-only route | No name resolves at all | Yes, from `LinkProperties` |
| Strict private DNS, forwarder | The filter is bypassed | Yes |
| App with its own DNS resolver | The filter is bypassed | Generally not |
| Address already known, DNS-only route | Traffic passes | No |
| Site visited just before it is blocked | Android keeps its address for a while, so it still opens until that expires or protection is turned off and on | No |
| VPN process dies (low memory, crash) | Traffic is unfiltered for a few seconds: the guard service is restarted and sets the VPN up again (seen on Android 14) | Not needed |
| The user force-stops the app | Traffic is unfiltered; nothing restarts, the periodic check is cancelled | When the app is opened |
| Another VPN takes over | Ours is revoked | Yes, `onRevoke` |
| Reboot without always-on VPN | The app sets the VPN up again if the agreement still holds. An abrupt `adb reboot` of an emulator can lose a recent agreement | Yes |
| Always-on VPN | Started at boot and restarted after a crash | Not tested |
| "Block connections without VPN" | No internet, even while the DNS-only filter runs: everything outside the VPN is refused (seen on Android 14) | Yes, `isLockdownEnabled` (Android 10) |

## Real state

The Rust core derives the state from what was observed (`ProtectionState::observe`). "Active" needs a VPN that is set up and a witness name, different each time, that Android fails to resolve and that the filter saw. A network change, a return to the app and the periodic check start a new verification.

- Strict private DNS removes the VPN and keeps the service waiting; filtering resumes when the setting changes back.
- A revoked VPN is never restarted on its own, which would fight the other VPN.
- A failed filter is set up again after 1, 5 and 30 seconds.
- A frozen one does not fail: every four seconds, a lookup the filter answers by itself is sent through the VPN. After two without any answer, the VPN is removed, whatever the network.
- A lookup waits eight seconds for its answer, and is sent again after two and four, to the next server if there is one: slow and lossy mobile networks need both.
- After two lookups in a row with no answer, Android is asked to test the network again (`reportNetworkConnectivity`). It is asked again twenty seconds later. If it still finds the network working after forty seconds, nothing has been answered, and lookups made after the first twenty seconds went unanswered too, the filter is in the way and the VPN is removed: a cut of half a minute does not remove it. If Android finds the network broken, removing the VPN would not help: it stays, and the screen says it is waiting for a network.
- A network whose DNS servers answer nobody is found broken by Android too, so protection stays and waits: without the VPN, the phone would use the same servers.
- A removal is notified once. The VPN is tried again after 30 seconds, 2 minutes and 10 minutes, then protection stays off. Five minutes without trouble forget what happened.
- Known limit: during a cut of two minutes that Android does not notice, the VPN is removed after about fifty seconds. It comes back by itself, with that one notification.
- With "block connections without VPN", removing it would block everything: a new one is set up instead.
- A periodic job looks about every quarter of an hour, with a notification if protection stopped. Android may delay it, and a forced stop of the app cancels it.
- "Replaced" is said only while a VPN that is not ours is active. Otherwise, after a revocation, "turned off".
- `VpnService.prepare` is never called just to know the state while another VPN is active: with an agreement already given, it takes the VPN's place back and disconnects the other one.
- Each problem is notified once, until it is solved or changes.

## After a restart

The app is woken when the phone starts and after an update. If the agreement still holds, the VPN is set up again; otherwise a notification says that nothing is filtered. Android's always-on VPN is offered with its way in, never imposed, with a warning against "Block connections without VPN".

## Why a guard service

`START_STICKY` alone does not bring a VPN service back. When the process dies, the VPN interface disappears before the system has recorded the death. `Vpn.interfaceRemoved` then unbinds the service, meets a `DeadObjectException`, and the service is dropped from the list of services to restart, so no restart is scheduled. `ProtectionGuardService`, a started service that nothing binds, is restarted as usual and sets the VPN up again. Android delays repeated restarts longer each time, which the periodic job covers.

To trigger the periodic check by hand: `adb shell cmd jobscheduler run -f <package> 1`.

## Requirements for the next steps

- Keep the DNS servers of the user's network and add none. Nothing is logged.
- Handle IPv6 and DNS over TCP.
- Answer the canary domain `use-application-dns.net` so Firefox does not turn on its own encrypted DNS.
- If strict private DNS is turned on while filtering, stop the filter cleanly and tell the user, without cutting the internet.
- If the filter fails, try to restart it. A periodic check notifies the user if protection stopped.
- When the filter cannot run, traffic passes and the user is warned. Always-on VPN is offered, not imposed.
- Show "active" only when the VPN is established, a probe name is blocked by our filter and strict private DNS is off. Never promise complete blocking.
- The pull request that adds the `INTERNET` permission also updates every text saying the app has no internet access.
- Per-app cut is offered from Android 10; site filtering on every supported version.

## The packet relay

**Not in the published app.** Only a build made with `-Pfocusguard.appCut=true` can start it. In two emulator runs (Android 10 and 16), no lookup sent to the VPN was answered for minutes once apps were cut, the whole device with it, and the fallback below did not happen. The cause is not known yet. What follows describes the code that is kept.

Cutting an app needs all of the device's traffic: Android gives no way to cut an app while taking only its lookups. So there are two regimes. With sites alone, the VPN takes the lookups and nothing else. While apps are being cut, it takes every packet, and the relay (`focus-protection::relay`) passes on what is not refused.

`ipstack` and `smoltcp` were compared. `smoltcp` alone is enough, and it was already shipped for DNS over TCP: a mature TCP implementation, no asynchronous runtime, and no input or output of its own, so the relay can be tested and fuzzed against a simulated application and network. `ipstack` (1.1.1) is built on `tokio`, which would have added a runtime and a second model to the core.

A connection is terminated by `smoltcp` and matched with a socket outside the VPN. The far end is connected first, so the app sees a refusal when the far end refuses. UDP (HTTP/3 and calls included) and pings are passed along. The owner of a connection comes from `ConnectivityManager.getConnectionOwnerUid`, which exists from Android 10. An unknown owner is let through.

If the relay stops or can't start, the DNS-only filter takes over, the Internet comes back and the user is told apps are not cut.

Limits while apps are cut:

- A cut app can still look up names, and can still be pinged out of: Android does not say which app a ping belongs to.
- Multicast is dropped, so finding devices on the local network may not work. Fragmented packets are dropped.
- Connections are interrupted when the cut starts and stops.
- The relay costs speed and battery. On an Android 14 emulator, downloads ran at 26 to 36 Mbit/s through it, against 41 to 48 without. Battery use was not measured.

## Google Play

The [VpnService policy](https://support.google.com/googleplay/android-developer/answer/12564964) lists allowed uses whose wording assumes a remote server. A local-only VPN is not addressed. GitHub releases come first; ask Play support before aiming for the store.

## Adult-domain list

The app ships the porn-only variant of StevenBlack/hosts, off by default, with its source and attributions in `apps/android/app/src/main/assets/adult-domains.NOTICE.txt`: 76,855 domains in 615 KB, and none of the 347 legitimate sites blocked, which the tests check on every run. Compared with OISD NSFW (510,028 domains, 29 December 2026), which is not distributed, it covers 4.2% of that list's domains; 50.3% of its own are covered by OISD. Domain counts are not traffic: this says nothing about how often a person would meet an unlisted site.

A list is compiled into sorted 64-bit fingerprints (`DomainList`). Measured on a Windows PC, against the 347 legitimate sites in `crates/focus-protection/tests/false_positives.rs`:

| List | Entries | Memory, compact | Memory, set of strings | Compressed, compact | Legitimate sites blocked |
| --- | --- | --- | --- | --- | --- |
| OISD NSFW | 510,032 | 4.1 MB | 34.5 MB | 3.9 MB | 0 |
| HaGeZi NSFW | 314,423 | 2.5 MB | 17.8 MB | 2.4 MB | 2 (sex education) |
| StevenBlack porn-only | 76,855 | 0.6 MB | 4.5 MB | 0.6 MB | 0 |
| Sinfonietta | 61,163 | 0.5 MB | 4.3 MB | 0.5 MB | 0 |

A lookup took under 0.2 µs. No site blocked in this sample does not mean no false positives, and coverage of adult sites was not measured.

### Licences

**OISD** ([repository](https://github.com/sjhgvr/oisd)) is published under GPL-3.0, which can be combined with AGPL-3.0. Its [NSFW sources](https://oisd.nl/includedlists/nsfw) are more than 30 providers, of which the page labels a licence for only 3, and part of the list is extracted from third-party websites. The provenance of the whole list therefore cannot be established. The other providers' repositories were not checked one by one.

**StevenBlack porn-only** ([repository](https://github.com/StevenBlack/hosts)) is built from six sources, and the project records a licence for each: MIT or CC BY 4.0. Both are compatible, CC BY 4.0 with attribution. These records were not checked in the upstream repositories.

Which list to ship is still open. Whichever it is, the pull request that adds it must also add its notices, the source version used and the command that compiled it.
