use jni::{jni_sig, jni_str, EnvUnowned};
use jni::errors::{LogErrorAndDefault, Result as JniResult, ThrowRuntimeExAndDefault};
use jni::objects::{Global, JClass, JObject, JString};
use jni::sys::jint;
use jni::JavaVM;

use arti_client::{BootstrapBehavior, DormantMode, TorClient};
use arti_client::config::TorClientConfigBuilder;
// `kind()` is a trait method (tor_error::HasKind), not inherent, so the trait has to be in
// scope wherever we classify a connect failure. Both are re-exported by arti-client.
use arti_client::HasKind;
use tor_rtcompat::PreferredRuntime;

use std::sync::{Arc, Mutex, Once};
use std::path::PathBuf;
use anyhow::Result;

// ============================================================================
// Global State
// ============================================================================

static ARTI_CLIENT: Mutex<Option<Arc<TorClient<PreferredRuntime>>>> = Mutex::new(None);
static TOKIO_RUNTIME: Mutex<Option<tokio::runtime::Runtime>> = Mutex::new(None);
static JAVA_VM: Mutex<Option<JavaVM>> = Mutex::new(None);
static LOG_CALLBACK: Mutex<Option<Global<JObject<'static>>>> = Mutex::new(None);
static SOCKS_TASK: Mutex<Option<tokio::task::JoinHandle<()>>> = Mutex::new(None);
// The background directory download started by initialize(). It holds an Arc<TorClient>, so
// destroy() must abort it too — otherwise the client cannot drop, the state file lock is never
// released, and the next initialize() fails.
static BOOTSTRAP_TASK: Mutex<Option<tokio::task::JoinHandle<()>>> = Mutex::new(None);
// Per-connection handler tasks. Tracked so destroy() can abort in-flight handlers
// — otherwise their Arc<TorClient> clones keep the client alive and the
// state file lock would not be released for the next initialize().
static HANDLER_TASKS: Mutex<Vec<tokio::task::JoinHandle<()>>> = Mutex::new(Vec::new());
static INIT_ONCE: Once = Once::new();
// The handle every SOCKS stream connects through. None means the base client in ARTI_CLIENT.
// rotateCircuits() swaps in a fresh `isolated_client()`: the same guards, consensus and channels,
// but streams that never share a circuit with the earlier ones, so every new connection is built
// on a new circuit with a new exit (Tor's NEWNYM, without dropping the client). It shares the base
// client's internals, so destroy() has to drop it too or the state file lock outlives the client.
static STREAM_CLIENT: Mutex<Option<Arc<TorClient<PreferredRuntime>>>> = Mutex::new(None);
// Pushes every bootstrap status change to Kotlin (setStatusCallback), so it no longer polls.
static STATUS_CALLBACK: Mutex<Option<Global<JObject<'static>>>> = Mutex::new(None);
static STATUS_TASK: Mutex<Option<tokio::task::JoinHandle<()>>> = Mutex::new(None);
static TRACING_ONCE: Once = Once::new();

// ============================================================================
// Logging
// ============================================================================

fn send_log_to_java(message: String) { #[cfg(feature = "ffi")] ffi::forward_log(&message);
    let vm_opt = JAVA_VM.lock().unwrap();
    let callback_opt = LOG_CALLBACK.lock().unwrap();

    if let (Some(vm), Some(callback)) = (vm_opt.as_ref(), callback_opt.as_ref()) {
        // jni 0.22 only hands out an `Env` inside a closure, borrowed from an
        // attachment pinned to the stack; it also pushes a local-reference frame
        // per call, so `jmessage` is released when the closure returns instead of
        // accumulating on this long-lived logging thread.
        let _ = vm.attach_current_thread(|env| -> JniResult<()> {
            if let Ok(jmessage) = env.new_string(&message) {
                let _ = env.call_method(
                    &**callback,
                    jni_str!("onLogLine"),
                    jni_sig!("(Ljava/lang/String;)V"),
                    &[(&jmessage).into()],
                );
            }
            Ok(())
        });
    }
}

macro_rules! log_info {
    ($($arg:tt)*) => {{
        let msg = format!($($arg)*);
        send_log_to_java(msg);
    }};
}

macro_rules! log_error {
    ($($arg:tt)*) => {{
        let msg = format!("ERROR: {}", format!($($arg)*));
        send_log_to_java(msg);
    }};
}

// ============================================================================
// Arti's own warnings (tracing), forwarded to the log callback, rate-limited
// ============================================================================
//
// Arti reports what goes wrong inside it (a guard it gave up on, a consensus it could not
// validate, a clock skew, a channel it closed) through `tracing`, and until now nothing listened,
// so none of it reached the app's log. This subscriber forwards WARN and ERROR events only, one
// line each ("WARN [target] message key=value"), and drops everything else at the callsite, so a
// disabled INFO/DEBUG event costs Arti one cached check.
//
// A wedged Arti repeats the same warning thousands of times, so each callsite gets at most one
// line per TRACE_CALLSITE_WINDOW, and all of them together at most TRACE_LINES_PER_MINUTE. A
// line says how many like it were held back since the last one.

const TRACE_CALLSITE_WINDOW: std::time::Duration = std::time::Duration::from_secs(10);
const TRACE_LINES_PER_MINUTE: u32 = 30;

// Keys are callsite addresses, not attacker input, so the default (const-constructible) hasher is fine.
type CallsiteHasher = std::hash::BuildHasherDefault<std::collections::hash_map::DefaultHasher>;

struct TraceBudget {
    /// Per callsite (its metadata address): when it last got a line, and how many it held back since.
    callsites: std::collections::HashMap<usize, (std::time::Instant, u32), CallsiteHasher>,
    minute_start: Option<std::time::Instant>,
    lines_this_minute: u32,
}

static TRACE_BUDGET: Mutex<TraceBudget> = Mutex::new(TraceBudget {
    callsites: std::collections::HashMap::with_hasher(CallsiteHasher::new()),
    minute_start: None,
    lines_this_minute: 0,
});

/// Some(held back so far) when this callsite may log now, None when it must stay quiet.
fn trace_budget_allows(callsite: usize) -> Option<u32> {
    let now = std::time::Instant::now();
    let mut budget = TRACE_BUDGET.lock().unwrap_or_else(|p| p.into_inner());
    let suppressed = match budget.callsites.get_mut(&callsite) {
        Some((last, held)) if now.duration_since(*last) < TRACE_CALLSITE_WINDOW => {
            *held += 1;
            return None;
        }
        Some((_, held)) => *held,
        None => 0,
    };
    let fresh_minute = match budget.minute_start {
        Some(start) => now.duration_since(start) >= std::time::Duration::from_secs(60),
        None => true,
    };
    if fresh_minute {
        budget.minute_start = Some(now);
        budget.lines_this_minute = 0;
    }
    if budget.lines_this_minute >= TRACE_LINES_PER_MINUTE {
        if let Some((_, held)) = budget.callsites.get_mut(&callsite) {
            *held += 1;
        } else {
            // "Last line" far enough back that the next allowed event goes out. checked_sub: an
            // Instant underflow panics, and this crate aborts on panic.
            let long_ago = now.checked_sub(TRACE_CALLSITE_WINDOW).unwrap_or(now);
            budget.callsites.insert(callsite, (long_ago, 1));
        }
        return None;
    }
    budget.lines_this_minute += 1;
    // Bounded by the number of WARN/ERROR callsites compiled into Arti: a few hundred at most.
    budget.callsites.insert(callsite, (now, 0));
    Some(suppressed)
}

struct LineVisitor {
    message: String,
    fields: String,
}

impl tracing::field::Visit for LineVisitor {
    fn record_debug(&mut self, field: &tracing::field::Field, value: &dyn std::fmt::Debug) {
        use std::fmt::Write;
        if field.name() == "message" {
            let _ = write!(self.message, "{:?}", value);
        } else {
            let _ = write!(self.fields, " {}={:?}", field.name(), value);
        }
    }

    fn record_str(&mut self, field: &tracing::field::Field, value: &str) {
        use std::fmt::Write;
        if field.name() == "message" {
            self.message.push_str(value);
        } else {
            let _ = write!(self.fields, " {}={}", field.name(), value);
        }
    }
}

struct WarnForwarder;

fn is_forwarded(metadata: &tracing::Metadata<'_>) -> bool {
    // tracing orders levels by verbosity: ERROR < WARN < INFO < DEBUG < TRACE.
    metadata.is_event() && *metadata.level() <= tracing::Level::WARN
}

impl tracing::Subscriber for WarnForwarder {
    fn register_callsite(&self, metadata: &'static tracing::Metadata<'static>) -> tracing::subscriber::Interest {
        if is_forwarded(metadata) {
            tracing::subscriber::Interest::always()
        } else {
            tracing::subscriber::Interest::never()
        }
    }

    fn enabled(&self, metadata: &tracing::Metadata<'_>) -> bool {
        is_forwarded(metadata)
    }

    fn max_level_hint(&self) -> Option<tracing::level_filters::LevelFilter> {
        Some(tracing::level_filters::LevelFilter::WARN)
    }

    // Spans are never enabled (register_callsite says never), so these are never called with
    // anything that matters. An id has to be non-zero.
    fn new_span(&self, _span: &tracing::span::Attributes<'_>) -> tracing::span::Id {
        tracing::span::Id::from_u64(1)
    }

    fn record(&self, _span: &tracing::span::Id, _values: &tracing::span::Record<'_>) {}

    fn record_follows_from(&self, _span: &tracing::span::Id, _follows: &tracing::span::Id) {}

    fn event(&self, event: &tracing::Event<'_>) {
        let metadata = event.metadata();
        let suppressed = match trace_budget_allows(metadata as *const _ as usize) {
            Some(n) => n,
            None => return,
        };
        let mut visitor = LineVisitor { message: String::new(), fields: String::new() };
        event.record(&mut visitor);
        let held = if suppressed > 0 { format!(" ({} more like this held back)", suppressed) } else { String::new() };
        send_log_to_java(format!(
            "{} [{}] {}{}{}",
            metadata.level(),
            metadata.target(),
            visitor.message,
            visitor.fields,
            held
        ));
    }

    fn enter(&self, _span: &tracing::span::Id) {}

    fn exit(&self, _span: &tracing::span::Id) {}
}

/// Installs [WarnForwarder] as the process-wide tracing subscriber, once. Called when the log
/// callback is set, so the lines have somewhere to go. Fails quietly if the host process already
/// installed a subscriber of its own.
fn install_tracing_forwarder() {
    TRACING_ONCE.call_once(|| {
        if tracing::subscriber::set_global_default(WarnForwarder).is_err() {
            log_info!("A tracing subscriber was already installed; Arti warnings are not forwarded");
        }
    });
}

// ============================================================================
// Bootstrap status, pushed
// ============================================================================

fn send_status_to_java(permille: i32, ready: bool) {
    #[cfg(feature = "ffi")]
    ffi::forward_status(permille, ready);
    let vm_opt = JAVA_VM.lock().unwrap();
    let callback_opt = STATUS_CALLBACK.lock().unwrap();

    if let (Some(vm), Some(callback)) = (vm_opt.as_ref(), callback_opt.as_ref()) {
        let _ = vm.attach_current_thread(|env| -> JniResult<()> {
            let _ = env.call_method(
                &**callback,
                jni_str!("onBootstrapStatus"),
                jni_sig!("(II)V"),
                &[jni::JValue::Int(permille), jni::JValue::Int(ready as jint)],
            );
            Ok(())
        });
    }
}

fn status_permille(status: &arti_client::status::BootstrapStatus) -> i32 {
    (status.as_frac() * 1000.0).clamp(0.0, 1000.0) as i32
}

/// Follows [TorClient::bootstrap_events] for this client and pushes every distinct
/// (progress, ready) pair, the current one first. Replaces any previous watcher. Must run inside
/// the Tokio runtime. The receiver does not hold the client, so it never keeps it alive, but
/// destroy() aborts it anyway so a dead client's status cannot arrive after the next one's.
fn spawn_status_watcher(client: &Arc<TorClient<PreferredRuntime>>) {
    use futures::StreamExt;

    let mut events = client.bootstrap_events();
    let first = client.bootstrap_status();
    let handle = tokio::spawn(async move {
        let mut last = (status_permille(&first), first.ready_for_traffic());
        send_status_to_java(last.0, last.1);
        while let Some(status) = events.next().await {
            let next = (status_permille(&status), status.ready_for_traffic());
            if next != last {
                last = next;
                send_status_to_java(next.0, next.1);
            }
        }
    });
    if let Some(previous) = STATUS_TASK.lock().unwrap().replace(handle) {
        previous.abort();
    }
}

/// The client SOCKS streams connect through: the rotated handle if there is one, else the base.
fn stream_client(base: &Arc<TorClient<PreferredRuntime>>) -> Arc<TorClient<PreferredRuntime>> {
    match STREAM_CLIENT.lock().unwrap().as_ref() {
        Some(rotated) => Arc::clone(rotated),
        None => Arc::clone(base),
    }
}

/// New streams go out on new circuits (see STREAM_CLIENT). 0 = ok, -1 = no client.
fn rotate_circuits() -> i32 {
    let base = match ARTI_CLIENT.lock().unwrap().as_ref() {
        Some(c) => Arc::clone(c),
        None => return -1,
    };
    *STREAM_CLIENT.lock().unwrap() = Some(base.isolated_client());
    log_info!("Rotated circuits: new streams use fresh circuits and exits");
    0
}

/// Soft dormancy suspends Arti's periodic background work (directory refreshes, guard probes,
/// channel padding); any stream wakes it again on its own. 0 = ok, -1 = no client.
fn set_dormant(dormant: bool) -> i32 {
    // Clone and release the lock first: the log line below calls into Java.
    let client = match ARTI_CLIENT.lock().unwrap().as_ref() {
        Some(c) => Arc::clone(c),
        None => return -1,
    };
    client.set_dormant(if dormant { DormantMode::Soft } else { DormantMode::Normal });
    log_info!("Dormant mode: {}", if dormant { "soft" } else { "normal" });
    0
}

/// Aborts a task and waits (up to 1 s) until it has been dropped, so whatever it owned, such as a
/// bound listener, is released when this returns.
fn abort_and_wait(runtime: &tokio::runtime::Handle, handle: tokio::task::JoinHandle<()>) {
    handle.abort();
    runtime.block_on(async {
        let _ = tokio::time::timeout(tokio::time::Duration::from_secs(1), handle).await;
    });
}

// ============================================================================
// JNI Functions — package: com.vitorpamplona.amethyst.ui.tor
// ============================================================================

#[no_mangle]
pub extern "C" fn Java_com_vitorpamplona_amethyst_ui_tor_ArtiNative_getVersion<'caller>(
    mut env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> JString<'caller> {
    // jni 0.22: the raw environment pointer is FFI-only (`EnvUnowned`); JNI calls
    // need the `Env` that `with_env` borrows for the closure. `resolve` maps an
    // `Err` to the policy — here a Java RuntimeException plus a null return —
    // rather than losing it.
    //
    // Only the `Err` half is live: the policy's panic half runs through
    // `catch_unwind`, which catches nothing under this crate's
    // `panic = "abort"` release profile, so a panic in here still takes the
    // process down exactly as it did before the migration.
    env.with_env(|env| -> JniResult<JString<'caller>> {
        if JAVA_VM.lock().unwrap().is_none() {
            if let Ok(vm) = env.get_java_vm() {
                *JAVA_VM.lock().unwrap() = Some(vm);
            }
        }

        let version = format!("Arti {} (custom build with rustls)", env!("CARGO_PKG_VERSION"));
        env.new_string(version)
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

#[no_mangle]
pub extern "C" fn Java_com_vitorpamplona_amethyst_ui_tor_ArtiNative_setLogCallback<'caller>(
    mut env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    callback: JObject<'caller>,
) {
    env.with_env(|env| -> JniResult<()> {
        if JAVA_VM.lock().unwrap().is_none() {
            if let Ok(vm) = env.get_java_vm() {
                *JAVA_VM.lock().unwrap() = Some(vm);
            }
        }

        if let Ok(global_ref) = env.new_global_ref(&callback) {
            *LOG_CALLBACK.lock().unwrap() = Some(global_ref);
            log_info!("Log callback registered");
            install_tracing_forwarder();
        }
        Ok(())
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// Registers the receiver of bootstrap status changes: `onBootstrapStatus(int permille, int ready)`,
/// called on Arti's threads with every distinct (progress, ready) pair, the current one first, from
/// the next initialize() on. Replaces the 500 ms poll of isBootstrapped/bootstrapProgressPermille.
#[no_mangle]
pub extern "C" fn Java_com_vitorpamplona_amethyst_ui_tor_ArtiNative_setStatusCallback<'caller>(
    mut env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    callback: JObject<'caller>,
) {
    env.with_env(|env| -> JniResult<()> {
        if JAVA_VM.lock().unwrap().is_none() {
            if let Ok(vm) = env.get_java_vm() {
                *JAVA_VM.lock().unwrap() = Some(vm);
            }
        }

        if let Ok(global_ref) = env.new_global_ref(&callback) {
            *STATUS_CALLBACK.lock().unwrap() = Some(global_ref);
        }
        Ok(())
    })
    .resolve::<ThrowRuntimeExAndDefault>()
}

/// New SOCKS streams go out on fresh circuits through fresh exits, without dropping the client,
/// its guards or its consensus. Streams already open keep their circuits. 0 = ok, -1 = no client.
#[no_mangle]
pub extern "C" fn Java_com_vitorpamplona_amethyst_ui_tor_ArtiNative_rotateCircuits(
    _env: EnvUnowned,
    _class: JClass,
) -> jint {
    rotate_circuits()
}

/// 1 = soft dormant (background work suspended until the next stream), 0 = normal.
/// Returns 0 = ok, -1 = no client.
#[no_mangle]
pub extern "C" fn Java_com_vitorpamplona_amethyst_ui_tor_ArtiNative_setDormant(
    _env: EnvUnowned,
    _class: JClass,
    dormant: jint,
) -> jint {
    set_dormant(dormant != 0)
}

/// Initialize Arti runtime and bootstrap the TorClient.
/// The TorClient is created once and reused for the app's lifetime.
#[no_mangle]
pub extern "C" fn Java_com_vitorpamplona_amethyst_ui_tor_ArtiNative_initialize<'caller>(
    mut env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    data_dir: JString<'caller>,
) -> jint {
    // Everything JNI-owned is read inside this closure; the rest of the function
    // is pure Rust that blocks on Tokio, which must not hold an `Env`.
    //
    // `None` carries a failed read, because it is `Option::default()` and so is
    // also what the policy yields for an `Err`. Both end at the same `-1` the
    // old `Err` arm returned. Resolving to `jint` directly would have defaulted
    // to `0`, the value this API reports as success.
    //
    // The already-initialized check deliberately stays *outside* the closure,
    // against the whole `Option`: threading it through as a sentinel value
    // would leave that sentinel to be re-tested after the closure, and a
    // concurrent destroy() landing in between would let it through as the data
    // directory.
    let data_dir_str: Option<String> = env
        .with_env(|env| -> JniResult<Option<String>> {
            if JAVA_VM.lock().unwrap().is_none() {
                if let Ok(vm) = env.get_java_vm() {
                    *JAVA_VM.lock().unwrap() = Some(vm);
                }
            }

            Ok(match data_dir.try_to_string(env) {
                Ok(s) => Some(s),
                Err(e) => {
                    log_error!("Failed to convert data_dir: {:?}", e);
                    None
                }
            })
        })
        .resolve::<LogErrorAndDefault>();

    // Already initialized — skip
    if ARTI_CLIENT.lock().unwrap().is_some() {
        log_info!("Arti already initialized, reusing existing client");
        return 0;
    }

    let data_dir_str: String = match data_dir_str {
        Some(s) => s,
        None => return -1,
    };

    log_info!("Initializing Arti with data directory: {}", data_dir_str);

    INIT_ONCE.call_once(|| {
        // arti-v2.3.0's tor-rtcompat no longer installs a rustls CryptoProvider
        // implicitly — without this, TorClient::create_bootstrapped panics on
        // first TLS handshake. install_default() returns Err if a provider is
        // already installed, which is fine; we just want at-least-one.
        let _ = rustls::crypto::ring::default_provider().install_default();

        match tokio::runtime::Builder::new_multi_thread()
            .enable_all()
            .build()
        {
            Ok(rt) => {
                log_info!("Tokio runtime created successfully");
                *TOKIO_RUNTIME.lock().unwrap() = Some(rt);
            }
            Err(e) => {
                log_error!("Failed to create Tokio runtime: {:?}", e);
            }
        }
    });

    let runtime_guard = TOKIO_RUNTIME.lock().unwrap();
    let runtime = match runtime_guard.as_ref() {
        Some(rt) => rt,
        None => {
            log_error!("Tokio runtime not initialized");
            return -2;
        }
    };

    let data_path = PathBuf::from(data_dir_str);
    let cache_dir = data_path.join("cache");
    let state_dir = data_path.join("state");

    std::fs::create_dir_all(&cache_dir).ok();
    std::fs::create_dir_all(&state_dir).ok();

    let outcome: jint = runtime.block_on(async {
        log_info!("Creating Arti client...");

        let mut builder = TorClientConfigBuilder::from_directories(state_dir, cache_dir);

        // Arti's fs-mistrust walks every parent of the state dir and rejects any
        // that has an "unsafe" owner. On Android the app's private filesDir is
        // sandboxed by the OS, so the default strict check is correct. On JVM
        // host runs (TorArtiNativeIntegrationTest) the data dir lives under
        // /tmp and the check trips on container-style ownership of `/` (UID 999
        // etc.). Disable it for non-Android targets — these are the test/dev
        // surface, not a user-facing binary.
        #[cfg(not(target_os = "android"))]
        {
            builder.storage().permissions().dangerously_trust_everyone();
        }

        let config = match builder.build() {
            Ok(c) => c,
            Err(e) => {
                log_error!("Failed to build Tor config: {:?}", e);
                return -3;
            }
        };

        // Create the client WITHOUT waiting for the directory.
        //
        // `create_bootstrapped` used to block this JNI call — and the Kotlin lifecycle lock it
        // holds — for the entire directory download: 12.6-33.8s measured on a cold install. The
        // app treated Tor as absent for all of it, because `activePortOrNull` stays null until
        // status flips to Active, so every relay dial fell back to 127.0.0.1:9050 (the Orbot
        // default) where nothing listens, and failed instantly into backoff.
        //
        // With `BootstrapBehavior::OnDemand` the client is usable the moment it exists and each
        // stream waits for the directory itself. The SOCKS proxy binds right away, so a dial
        // issued mid-download queues on its own circuit instead of failing. Readiness stops being
        // a global gate the app has to poll and becomes a property of individual connections.
        //
        // The `_async` variant is deliberate: it allows a short grace period for the state file
        // lock, which a destroy()/initialize() cycle needs, where the sync one waits not at all.
        let client = match TorClient::builder()
            .config(config)
            .bootstrap_behavior(BootstrapBehavior::OnDemand)
            .create_unbootstrapped_async()
            .await
        {
            // Arti 2.4.0 made every TorClient constructor return an Arc<TorClient>
            // (TorClient itself is no longer Clone), so there is nothing to wrap here.
            Ok(c) => c,
            Err(e) => {
                log_error!("Failed to create Tor client: {:?}", e);
                return -3;
            }
        };

        *ARTI_CLIENT.lock().unwrap() = Some(Arc::clone(&client));
        *STREAM_CLIENT.lock().unwrap() = None;
        spawn_status_watcher(&client);

        // Start the download now rather than leaving it for the first stream to trigger, so it
        // overlaps the login screen exactly as it used to, and publish the outcome so Kotlin can
        // move the status from Bootstrapping to Active at the right moment.
        let handle = tokio::spawn(async move {
            let started = std::time::Instant::now();
            match client.bootstrap().await {
                Ok(()) => log_info!(
                    "Arti directory bootstrap complete after {}ms",
                    started.elapsed().as_millis()
                ),
                // Not fatal and deliberately not latched anywhere: with OnDemand the next stream
                // retries the bootstrap on its own, and isBootstrapped() reports live readiness, so
                // a recovery after this point is picked up without us having to model it.
                Err(e) => log_error!(
                    "Arti directory bootstrap failed after {}ms (streams will retry): {:?}",
                    started.elapsed().as_millis(),
                    e
                ),
            }
        });
        if let Some(previous) = BOOTSTRAP_TASK.lock().unwrap().replace(handle) {
            previous.abort();
        }

        log_info!("Arti client created (unbootstrapped; directory downloading in background)");
        0
    });

    if outcome == 0 {
        log_info!("Arti initialized successfully");
    }
    outcome
}

/// Start the SOCKS5 proxy on the specified port.
/// Can be called multiple times — stops any existing listener first.
#[no_mangle]
pub extern "C" fn Java_com_vitorpamplona_amethyst_ui_tor_ArtiNative_startSocksProxy(
    _env: EnvUnowned,
    _class: JClass,
    port: jint,
) -> jint {
    log_info!("Starting SOCKS proxy on port {}", port);

    let client_guard = ARTI_CLIENT.lock().unwrap();
    let client = match client_guard.as_ref() {
        Some(c) => Arc::clone(c),
        None => {
            log_error!("Arti client not initialized — call initialize() first");
            return -1;
        }
    };
    drop(client_guard);

    let runtime_guard = TOKIO_RUNTIME.lock().unwrap();
    let runtime = match runtime_guard.as_ref() {
        Some(rt) => rt,
        None => {
            log_error!("Tokio runtime not initialized");
            return -2;
        }
    };

    // Stop any existing SOCKS server first, and wait for it: abort() only requests cancellation,
    // and the old socket closes when its task is dropped. Re-binding the same port before that
    // fails with "address in use", which pushed every restart onto the next port.
    if let Some(handle) = SOCKS_TASK.lock().unwrap().take() {
        log_info!("Aborting previous SOCKS server task");
        abort_and_wait(runtime.handle(), handle);
    }

    let addr = format!("127.0.0.1:{}", port);

    let bind_result = runtime.block_on(async {
        tokio::net::TcpListener::bind(&addr).await
    });

    let listener = match bind_result {
        Ok(l) => {
            log_info!("SOCKS proxy bound to {}", addr);
            l
        }
        Err(e) => {
            log_error!("Failed to bind SOCKS proxy to {}: {:?}", addr, e);
            return -3;
        }
    };

    let handle = runtime.spawn(async move {
        loop {
            match listener.accept().await {
                Ok((stream, _peer_addr)) => {
                    let client_clone = stream_client(&client);
                    let h = tokio::spawn(async move {
                        if let Err(e) = handle_socks_connection(stream, client_clone).await {
                            log_socks_error(&e);
                        }
                    });
                    let mut handlers = HANDLER_TASKS.lock().unwrap();
                    handlers.retain(|h| !h.is_finished());
                    handlers.push(h);
                }
                Err(e) => {
                    log_error!("Failed to accept SOCKS connection: {:?}", e);
                    break;
                }
            }
        }
    });

    *SOCKS_TASK.lock().unwrap() = Some(handle);
    log_info!("SOCKS proxy started on port {}", port);
    0
}

/// Maps an Arti connect failure onto the SOCKS5 reply code that means the same thing.
///
/// Why this matters: every failure used to be reported as 0x05 (connection refused), so a
/// domain that no longer exists, an exit that timed out, and a genuinely refused port were
/// indistinguishable to the client. Java's SOCKS client renders 0x05 as
/// `SocketException("SOCKS: Connection refused")`, so the whole failure taxonomy collapsed
/// into one opaque string and the caller could only apply its most generic retry policy.
/// Measured on a cold start: 639 of ~768 relay failures arrived this way.
///
/// The codes below are the ones Java surfaces with distinct messages, which is what lets the
/// caller tell "this relay is gone" from "this circuit had a bad minute":
///   0x01 general failure     -> "SOCKS server general failure"
///   0x02 not allowed         -> "SOCKS: Connection not allowed by ruleset"
///   0x03 network unreachable -> "SOCKS: Network unreachable"
///   0x04 host unreachable    -> "SOCKS: Host unreachable"
///   0x05 connection refused  -> "SOCKS: Connection refused"
///   0x06 TTL expired         -> "SOCKS: TTL expired"
///
/// Note on name-resolution failures: Arti documents `RemoteHostResolutionFailed` as
/// retryable, because an exit's resolver failing is not proof the name is dead. We still map
/// it to 0x04 rather than 0x01, because the caller's response to 0x04 is a bounded backoff,
/// not permanent condemnation — which *is* a retry, just a slower one. Probing the relays
/// that produced this error found 17 of 21 to be NXDOMAIN from a normal resolver, so the
/// conservative reading costs far more than it saves. `RemoteHostNotFound` (the unambiguous
/// case) maps to 0x04 too.
fn socks_reply_for(e: &arti_client::Error) -> u8 {
    use arti_client::ErrorKind::*;

    match e.kind() {
        // The name does not resolve, or the exit could not resolve it.
        RemoteHostNotFound | RemoteHostResolutionFailed => 0x04,
        // The host answered and said no. A real, specific refusal.
        RemoteConnectionRefused => 0x05,
        // The exit refuses this destination by policy; another exit may allow it.
        ExitPolicyRejected => 0x02,
        // No route from the exit.
        RemoteNetworkFailed => 0x03,
        // Timed out — transient by nature, at the exit or against our own threshold.
        ExitTimeout | RemoteNetworkTimeout => 0x06,
        // Anything else stays deliberately vague rather than being mislabelled.
        _ => 0x01,
    }
}

/// How long a client may take to send its SOCKS greeting and request. Our own clients send both
/// at once; this only bounds a peer that connects and never speaks, which used to hold a handler
/// task (and its Arc<TorClient>) forever.
const SOCKS_HANDSHAKE_TIMEOUT: std::time::Duration = std::time::Duration::from_secs(30);

/// A handshake we refused or a stream that ended badly. Carries no detail worth one line per
/// connection: the failures that matter (a connect through Tor that failed) are logged where
/// they happen, with the fields Kotlin parses.
#[derive(Debug)]
struct SocksError(String);

impl std::fmt::Display for SocksError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(&self.0)
    }
}

impl std::error::Error for SocksError {}

fn socks_err(message: impl Into<String>) -> anyhow::Error {
    SocksError(message.into()).into()
}

/// One line per kind of handler failure every 10 s at most: a client that keeps getting reset
/// mid-stream (a relay hanging up, an app killing its sockets) is routine, and logging each one as
/// an ERROR used to drown the lines that explain real failures.
fn log_socks_error(e: &anyhow::Error) {
    static LAST: Mutex<Option<(std::time::Instant, u32)>> = Mutex::new(None);
    let now = std::time::Instant::now();
    let held = {
        let mut last = LAST.lock().unwrap_or_else(|p| p.into_inner());
        match last.as_mut() {
            Some((at, held)) if now.duration_since(*at) < std::time::Duration::from_secs(10) => {
                *held += 1;
                return;
            }
            Some((at, held)) => {
                let h = *held;
                *at = now;
                *held = 0;
                h
            }
            None => {
                *last = Some((now, 0));
                0
            }
        }
    };
    if held > 0 {
        log_error!("SOCKS connection error: {} ({} more held back)", e, held);
    } else {
        log_error!("SOCKS connection error: {}", e);
    }
}

/// Whether the last full connect-failure detail went out long enough ago to send another. The
/// summary line goes out for every failure (TorFailureLedger and the AllGuardsDown counter in
/// Kotlin read it per failure); only the long Debug dump of the error is thinned.
fn connect_failure_detail_due() -> bool {
    static LAST: Mutex<Option<std::time::Instant>> = Mutex::new(None);
    let now = std::time::Instant::now();
    let mut last = LAST.lock().unwrap_or_else(|p| p.into_inner());
    match *last {
        Some(at) if now.duration_since(at) < std::time::Duration::from_secs(10) => false,
        _ => {
            *last = Some(now);
            true
        }
    }
}

const SOCKS_REPLY_TAIL: [u8; 6] = [0, 0, 0, 0, 0, 0];

async fn socks_reply(stream: &mut tokio::net::TcpStream, code: u8) -> std::io::Result<()> {
    use tokio::io::AsyncWriteExt;
    let mut reply = [0u8; 10];
    reply[0] = 0x05;
    reply[1] = code;
    reply[3] = 0x01;
    reply[4..].copy_from_slice(&SOCKS_REPLY_TAIL);
    stream.write_all(&reply).await
}

/// Reads the SOCKS5 greeting and CONNECT request field by field (RFC 1928), so a request split
/// across TCP segments, or a greeting and request that arrive together, parse the same way. Returns
/// None after it has already answered a request it will not serve.
async fn read_socks_request(stream: &mut tokio::net::TcpStream) -> Result<Option<(String, u16)>> {
    use tokio::io::{AsyncReadExt, AsyncWriteExt};

    let mut head = [0u8; 2];
    stream.read_exact(&mut head).await?;
    if head[0] != 0x05 {
        return Err(socks_err(format!("Unsupported SOCKS version: {}", head[0])));
    }
    let mut methods = vec![0u8; head[1] as usize];
    stream.read_exact(&mut methods).await?;
    if !methods.contains(&0x00) {
        // RFC 1928: 0xFF = no acceptable method, then the client closes.
        stream.write_all(&[0x05, 0xFF]).await?;
        return Err(socks_err("SOCKS client offered no 'no authentication' method"));
    }
    stream.write_all(&[0x05, 0x00]).await?;

    let mut request = [0u8; 4];
    stream.read_exact(&mut request).await?;
    let (version, cmd, atyp) = (request[0], request[1], request[3]);
    if version != 0x05 {
        return Err(socks_err(format!("Unsupported SOCKS version: {}", version)));
    }

    let host = match atyp {
        0x01 => {
            let mut ip = [0u8; 4];
            stream.read_exact(&mut ip).await?;
            std::net::Ipv4Addr::from(ip).to_string()
        }
        0x03 => {
            let mut len = [0u8; 1];
            stream.read_exact(&mut len).await?;
            let mut name = vec![0u8; len[0] as usize];
            stream.read_exact(&mut name).await?;
            String::from_utf8_lossy(&name).into_owned()
        }
        0x04 => {
            let mut ip = [0u8; 16];
            stream.read_exact(&mut ip).await?;
            std::net::Ipv6Addr::from(ip).to_string()
        }
        _ => {
            socks_reply(stream, 0x08).await?;
            return Err(socks_err(format!("Unsupported address type: {}", atyp)));
        }
    };
    let mut port = [0u8; 2];
    stream.read_exact(&mut port).await?;

    if cmd != 0x01 {
        socks_reply(stream, 0x07).await?;
        return Err(socks_err(format!("Unsupported SOCKS command: {}", cmd)));
    }
    Ok(Some((host, u16::from_be_bytes(port))))
}

async fn handle_socks_connection(
    mut stream: tokio::net::TcpStream,
    client: Arc<TorClient<PreferredRuntime>>,
) -> Result<()> {
    let request = match tokio::time::timeout(SOCKS_HANDSHAKE_TIMEOUT, read_socks_request(&mut stream)).await {
        Ok(r) => r?,
        Err(_) => return Err(socks_err("SOCKS handshake timed out")),
    };
    let (target_host, target_port) = match request {
        Some(target) => target,
        None => return Ok(()),
    };

    let tor_stream = match client.connect((target_host.as_str(), target_port)).await {
        Ok(s) => s,
        Err(e) => {
            let reply = socks_reply_for(&e);
            // One line per failure, always: Kotlin's TorFailureLedger parses
            // "Failed to connect through Tor to HOST:PORT: kind=KIND socks_reply=0xNN", and its
            // guard detector counts "AllGuardsDown" in these lines, so both stay on every line. The
            // full Debug form of the error is long (a chain of nested causes), so it rides along at
            // most once every 10 s.
            let detail = format!("{:?}", e);
            let guards = if detail.contains("AllGuardsDown") { " AllGuardsDown" } else { "" };
            if connect_failure_detail_due() {
                log_error!(
                    "Failed to connect through Tor to {}:{}: kind={:?} socks_reply=0x{:02x}{} {}",
                    target_host, target_port, e.kind(), reply, guards, detail
                );
            } else {
                log_error!(
                    "Failed to connect through Tor to {}:{}: kind={:?} socks_reply=0x{:02x}{}",
                    target_host, target_port, e.kind(), reply, guards
                );
            }
            socks_reply(&mut stream, reply).await?;
            return Ok(());
        }
    };

    socks_reply(&mut stream, 0x00).await?;

    // Forward until either side ends, then close the other one cleanly. Tor has no half-close:
    // closing our write side sends END, which ends the stream both ways, and an exit that ended the
    // stream will send nothing more. So waiting on the other direction after either EOF (as
    // copy_bidirectional does) only keeps this task, its TorClient handle and the dead stream alive
    // until the app gets round to closing a pooled socket, minutes later. Each copy flushes what it
    // read before it returns, and the shutdown sends the FIN (to the app) or the END (to the exit).
    use tokio::io::AsyncWriteExt;
    let (mut client_read, mut client_write) = stream.split();
    let (mut tor_read, mut tor_write) = tor_stream.split();
    let upstream = async {
        tokio::io::copy(&mut client_read, &mut tor_write).await?;
        tor_write.shutdown().await
    };
    let downstream = async {
        tokio::io::copy(&mut tor_read, &mut client_write).await?;
        client_write.shutdown().await
    };
    tokio::select! {
        r = upstream => r?,
        r = downstream => r?,
    }
    Ok(())
}

/// Stop the SOCKS proxy listener. The TorClient stays alive.
#[no_mangle]
pub extern "C" fn Java_com_vitorpamplona_amethyst_ui_tor_ArtiNative_stopSocksProxy(
    _env: EnvUnowned,
    _class: JClass,
) -> jint {
    log_info!("Stopping SOCKS proxy...");

    let previous = SOCKS_TASK.lock().unwrap().take();
    let rt_handle = TOKIO_RUNTIME
        .lock()
        .unwrap()
        .as_ref()
        .map(|rt| rt.handle().clone());
    if let (Some(handle), Some(rh)) = (previous, rt_handle) {
        abort_and_wait(&rh, handle);
    }

    // NOTE: TorClient is NOT destroyed — it persists for reuse.

    log_info!("SOCKS proxy stopped");
    0
}

/// Directory-download progress in permille (0..1000), or -1 when there is no client.
///
/// Lets Kotlin tell a slow download from a stalled one. A timeout cannot: measured cold downloads
/// ran 12.6-34.4s on the same hardware and network, so any fixed patience is either short enough to
/// kill healthy ones or long enough to sit on a dead one. Forward progress separates them exactly.
///
/// Deliberately does NOT surface `BootstrapStatus::blocked()`. Arti documents it as best-effort and
/// warns it "may declare that Arti is stuck for reasons that are incorrect; or it may declare that
/// the client is not stuck when in fact no progress is being made" — acting on that would trade a
/// measurable signal for a guess.
#[no_mangle]
pub extern "C" fn Java_com_vitorpamplona_amethyst_ui_tor_ArtiNative_bootstrapProgressPermille(
    _env: EnvUnowned,
    _class: JClass,
) -> jint {
    match ARTI_CLIENT.lock().unwrap().as_ref() {
        Some(client) => (client.bootstrap_status().as_frac() * 1000.0).clamp(0.0, 1000.0) as jint,
        None => -1,
    }
}

/// Live readiness: 1 = ready for traffic, 0 = not yet, -1 = no client at all.
///
/// Asks Arti itself (`bootstrap_status().ready_for_traffic()`, a cheap borrow-and-clone of a small
/// struct) rather than latching the outcome of the one background `bootstrap()` call. That call can
/// fail while the client stays perfectly usable — with OnDemand the next stream just retries — so a
/// latched failure would report "not bootstrapped" forever against a Tor that actually works,
/// leaving the UI wrong and the exit-rotation self-heal disabled.
#[no_mangle]
pub extern "C" fn Java_com_vitorpamplona_amethyst_ui_tor_ArtiNative_isBootstrapped(
    _env: EnvUnowned,
    _class: JClass,
) -> jint {
    match ARTI_CLIENT.lock().unwrap().as_ref() {
        Some(client) => {
            if client.bootstrap_status().ready_for_traffic() {
                1
            } else {
                0
            }
        }
        None => -1,
    }
}

/// Destroy the TorClient — used by self-heal paths in Kotlin when Tor is
/// stuck and the in-memory state (guards, circuits) needs to be rebuilt
/// from scratch. Aborts the SOCKS listener and all in-flight per-connection
/// handlers, then drops the static Arc so Arti's state file lock can be
/// released. The next call to [initialize] will create a fresh TorClient
/// (and re-bootstrap).
#[no_mangle]
pub extern "C" fn Java_com_vitorpamplona_amethyst_ui_tor_ArtiNative_destroy(
    _env: EnvUnowned,
    _class: JClass,
) -> jint {
    log_info!("Destroying Arti client");

    // Clone the runtime handle and release the TOKIO_RUNTIME mutex immediately —
    // we will hold it for ~500ms below, and other JNI calls that need the runtime
    // (e.g. a Kotlin start() racing with us) would otherwise block on this mutex.
    let rt_handle = TOKIO_RUNTIME
        .lock()
        .unwrap()
        .as_ref()
        .map(|rt| rt.handle().clone());

    // Abort the listener and wait for it to actually terminate before draining
    // HANDLER_TASKS. The accept loop has no .await between `accept` and
    // `HANDLER_TASKS.push(h)`, so abort() alone is racy: a handler can be spawned
    // and pushed AFTER our drain. Awaiting the JoinHandle (with timeout) closes
    // that window — no new handlers can be pushed once the listener task is gone.
    let socks_handle = SOCKS_TASK.lock().unwrap().take();
    if let (Some(h), Some(rh)) = (socks_handle, rt_handle.as_ref()) {
        h.abort();
        rh.block_on(async {
            let _ = tokio::time::timeout(tokio::time::Duration::from_secs(1), h).await;
        });
    }

    // The background directory download holds an Arc<TorClient> too, for as long as it runs —
    // which on a dead network is indefinitely. Abort it with the handlers or the state file lock
    // outlives this destroy() and the next initialize() cannot take it.
    if let Some(h) = BOOTSTRAP_TASK.lock().unwrap().take() {
        h.abort();
    }
    if let Some(h) = STATUS_TASK.lock().unwrap().take() {
        h.abort();
    }

    // Abort all in-flight handlers — each holds an Arc<TorClient> clone, and
    // the client cannot drop (state file lock cannot release) while any clone
    // is alive.
    let handlers = std::mem::take(&mut *HANDLER_TASKS.lock().unwrap());
    for h in &handlers {
        h.abort();
    }
    drop(handlers);

    // Give tokio a moment to actually cancel and drop the task frames so the
    // handler Arcs are released before we drop our static one.
    if let Some(rh) = rt_handle {
        rh.block_on(async {
            tokio::time::sleep(tokio::time::Duration::from_millis(500)).await;
        });
    }

    // Drop the static Arc. If any handler is still holding a clone, the TorClient stays alive
    // until that handler finishes — in which case the next initialize() fails and Kotlin leaves
    // status Connecting for TorManager's self-heal watchdog to retry. (It no longer wipes all Arti
    // data inline: that turned a transient failure into a lost guard sample and a lost consensus.)
    let _ = STREAM_CLIENT.lock().unwrap().take();
    let _ = ARTI_CLIENT.lock().unwrap().take();

    log_info!("Arti client destroyed");
    0
}

// ============================================================================
// C ABI for iOS — src/ffi.rs, only with `--features ffi` (build-arti-ios.sh)
// ============================================================================
//
// Appended at the end, and the one hook above (in send_log_to_java) kept on the line that was
// already there, so no existing line moves: rustc bakes the line/column of every `unwrap()` into
// the binary, and Android's libarti_android.so must stay byte-identical without the feature.
#[cfg(feature = "ffi")]
mod ffi;
