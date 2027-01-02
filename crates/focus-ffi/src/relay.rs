//! The packet relay, run on a thread of its own over the VPN's file descriptor.
//!
//! Only Unix has one. Elsewhere, where the bindings are generated, starting it
//! returns nothing.

use std::sync::Arc;

use crate::UpstreamQuery;

/// What the relay asks of the app. Called from the relay's thread.
#[uniffi::export(callback_interface)]
pub trait RelayHost: Send + Sync {
    /// Keeps a socket's traffic out of the VPN.
    fn protect(&self, socket: i32) -> bool;
    /// Whether the application behind a connection may use the network.
    fn allowed(
        &self,
        tcp: bool,
        source_ip: String,
        source_port: u16,
        destination_ip: String,
        destination_port: u16,
    ) -> bool;
    /// Sends a lookup to the network's DNS server, without waiting for it.
    fn resolve(&self, query: UpstreamQuery);
    /// The relay stopped by itself.
    fn failed(&self);
}

/// A running relay.
#[derive(uniffi::Object)]
pub struct PacketRelay {
    #[cfg(unix)]
    running: unix::Running,
}

/// Starts a relay over the VPN. It takes the file descriptor over, and closes it
/// when it stops. Nothing is returned if it can't start.
#[uniffi::export]
pub fn start_relay(
    tun: i32,
    host: Box<dyn RelayHost>,
    blocked: Vec<String>,
    allowed: Vec<String>,
    lists: Vec<Vec<u8>>,
    seed: u64,
) -> Option<Arc<PacketRelay>> {
    #[cfg(unix)]
    {
        let running = unix::start(tun, host, blocked, allowed, &lists, seed)?;
        Some(Arc::new(PacketRelay { running }))
    }
    #[cfg(not(unix))]
    {
        let _ = (tun, host, blocked, allowed, lists, seed);
        None
    }
}

#[cfg(unix)]
#[uniffi::export]
impl PacketRelay {
    /// Replaces the site rules.
    pub fn set_rules(&self, blocked: Vec<String>, allowed: Vec<String>, lists: Vec<Vec<u8>>) {
        self.running
            .handle
            .set_policy(unix::policy(&blocked, &allowed, &lists));
    }

    /// Delivers the network's answer to a lookup, or nothing if there was none.
    pub fn answer(&self, token: u64, answer: Option<Vec<u8>>) {
        self.running.handle.answer(token, answer);
    }

    /// Asks again which applications may use the network, and cuts the others.
    pub fn recheck(&self) {
        self.running.handle.recheck();
    }

    /// Whether a lookup for this witness name reached the filter.
    pub fn saw_witness(&self, name: String) -> bool {
        self.running.handle.saw_witness(&name)
    }

    /// What the relay's thread is doing, with its counts. No site and no app.
    pub fn progress(&self) -> String {
        self.running.handle.progress()
    }

    /// Stops the relay and closes the VPN's file descriptor.
    pub fn stop(&self) {
        self.running.stop();
    }
}

#[cfg(not(unix))]
#[uniffi::export]
impl PacketRelay {
    /// Replaces the site rules.
    pub fn set_rules(&self, blocked: Vec<String>, allowed: Vec<String>, lists: Vec<Vec<u8>>) {
        let _ = (blocked, allowed, lists);
    }

    /// Delivers the network's answer to a lookup, or nothing if there was none.
    pub fn answer(&self, token: u64, answer: Option<Vec<u8>>) {
        let _ = (token, answer);
    }

    /// Asks again which applications may use the network, and cuts the others.
    pub fn recheck(&self) {}

    /// Whether a lookup for this witness name reached the filter.
    pub fn saw_witness(&self, name: String) -> bool {
        let _ = name;
        false
    }

    /// What the relay's thread is doing, with its counts. No site and no app.
    pub fn progress(&self) -> String {
        String::new()
    }

    /// Stops the relay and closes the VPN's file descriptor.
    pub fn stop(&self) {}
}

#[cfg(unix)]
mod unix {
    use std::fs::File;
    use std::net::SocketAddr;
    use std::os::fd::{FromRawFd, OwnedFd, RawFd};
    use std::panic::{AssertUnwindSafe, catch_unwind};
    use std::sync::{Arc, Mutex, PoisonError};
    use std::thread::{self, JoinHandle};

    use focus_protection::engine::{Upstream, policy_of};
    use focus_protection::relay::Protocol;
    use focus_protection::relay::driver::{Handle, Host, prepare};
    use focus_protection::{DomainList, DomainPolicy};

    use super::RelayHost;
    use crate::UpstreamQuery;

    pub(super) struct Running {
        pub(super) handle: Handle,
        thread: Mutex<Option<JoinHandle<()>>>,
    }

    impl Running {
        pub(super) fn stop(&self) {
            self.handle.stop();
            let thread = self
                .thread
                .lock()
                .unwrap_or_else(PoisonError::into_inner)
                .take();
            if let Some(thread) = thread {
                // A panic was already reported by the thread itself.
                let _ = thread.join();
            }
        }
    }

    impl Drop for Running {
        fn drop(&mut self) {
            self.stop();
        }
    }

    pub(super) fn policy(
        blocked: &[String],
        allowed: &[String],
        lists: &[Vec<u8>],
    ) -> DomainPolicy {
        let mut policy = policy_of(blocked, allowed);
        policy.set_lists(
            lists
                .iter()
                .filter_map(|bytes| DomainList::from_bytes(bytes).ok())
                .map(Arc::new)
                .collect(),
        );
        policy
    }

    struct Adapter(Box<dyn RelayHost>);

    impl Host for Adapter {
        fn protect(&self, socket: RawFd) -> bool {
            self.0.protect(socket)
        }

        fn allowed(&self, protocol: Protocol, source: SocketAddr, destination: SocketAddr) -> bool {
            self.0.allowed(
                protocol == Protocol::Tcp,
                source.ip().to_string(),
                source.port(),
                destination.ip().to_string(),
                destination.port(),
            )
        }

        fn resolve(&self, query: Upstream) {
            self.0.resolve(UpstreamQuery {
                token: query.token,
                message: query.message,
                tcp: query.tcp,
            });
        }
    }

    pub(super) fn start(
        tun: i32,
        host: Box<dyn RelayHost>,
        blocked: Vec<String>,
        allowed: Vec<String>,
        lists: &[Vec<u8>],
        seed: u64,
    ) -> Option<Running> {
        if tun < 0 {
            return None;
        }
        // SAFETY: the app detached this open descriptor for the relay, which is its
        // only owner from here on.
        #[allow(unsafe_code)]
        let tun = File::from(unsafe { OwnedFd::from_raw_fd(tun) });
        let host = Arc::new(Adapter(host));
        let policy = policy(&blocked, &allowed, lists);
        let (handle, runner) =
            prepare(tun, Arc::clone(&host) as Arc<dyn Host>, policy, seed).ok()?;
        let thread = thread::Builder::new()
            .name("relay".into())
            .spawn(move || {
                let ended = catch_unwind(AssertUnwindSafe(|| runner.run()));
                if !matches!(ended, Ok(Ok(()))) {
                    host.0.failed();
                }
            })
            .ok()?;
        Some(Running {
            handle,
            thread: Mutex::new(Some(thread)),
        })
    }
}
