use std::os::unix::fs::MetadataExt;
use std::os::unix::net::{UnixListener, UnixStream};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};
use std::sync::{Arc, Mutex, PoisonError};
use std::thread;
use std::time::{Duration, Instant};

use swayconnect_sway::EnvSnapshot;
use swayconnect_testkit::{FakeSway, TestDirs};

use super::*;

/// How long a wedged connect may run before the runtime must have made progress.
const STALL_LIMIT: Duration = Duration::from_millis(500);
/// Head start so the lookup is inside its connect before the progress task is queued.
const LOOKUP_ENTER_WAIT: Duration = Duration::from_millis(100);
/// How often the filler's connection count is read while the accept queue fills.
const QUEUE_POLL_INTERVAL: Duration = Duration::from_millis(20);
const QUEUE_STABLE_POLLS: u32 = 3;
const QUEUE_FILL_LIMIT: Duration = Duration::from_secs(2);

fn node(id: u64, node_type: &str, focused: bool, children: Vec<Node>) -> Node {
    Node {
        id,
        node_type: node_type.to_owned(),
        focused,
        app_id: (node_type == "con" && children.is_empty()).then(|| "app".to_owned()),
        nodes: children,
        ..Node::default()
    }
}

#[test]
fn only_a_focused_window_counts() {
    let window = |id, focused| node(id, "con", focused, Vec::new());
    let tree = |workspace_focused, children| {
        node(
            1,
            "root",
            false,
            vec![node(3, "workspace", workspace_focused, children)],
        )
    };
    assert_eq!(
        focused_window(&tree(false, vec![window(6, false), window(7, true)])),
        Some(7)
    );
    assert_eq!(focused_window(&tree(true, vec![window(6, false)])), None);
    let split = node(9, "con", true, vec![window(6, false), window(7, false)]);
    assert_eq!(
        focused_window(&tree(false, vec![split])),
        None,
        "a focused split container is not a window"
    );

    let mut floating = tree(false, vec![window(6, false)]);
    floating.nodes[0].floating_nodes = vec![node(8, "floating_con", true, Vec::new())];
    floating.nodes[0].floating_nodes[0].app_id = Some("app".to_owned());
    assert_eq!(focused_window(&floating), Some(8));
}

/// Real sway 1.12 while fuzzel holds the keyboard as a layer surface: no node is focused, and
/// each node's `focus` list still leads to the window that gets the keys back.
#[test]
fn under_a_layer_surface_the_launcher_window_is_the_focus_chain_leaf() {
    let window = |id| node(id, "con", false, Vec::new());
    let workspace = |id, focused, children: Vec<Node>| {
        let focus = children.iter().rev().map(|child| child.id).collect();
        Node {
            focus,
            ..node(id, "workspace", focused, children)
        }
    };
    let root = |workspaces: Vec<Node>| Node {
        focus: workspaces.iter().map(|workspace| workspace.id).collect(),
        ..node(1, "root", false, workspaces)
    };
    let layer = root(vec![
        workspace(4, false, vec![window(5), window(7)]),
        workspace(9, false, vec![window(10)]),
    ]);
    assert_eq!(focused_window(&layer), None, "no window has the keyboard");
    assert_eq!(launcher_focus(&layer), LauncherFocus::Held(Some(7)));

    let empty = root(vec![workspace(4, false, Vec::new())]);
    assert_eq!(
        launcher_focus(&empty),
        LauncherFocus::Held(None),
        "the chain ends at a workspace"
    );
}

/// A focused node means that no layer surface holds the keyboard: the keys go to that node,
/// also when it is the window recorded at `launcher.open` (fuzzel has not mapped yet).
#[test]
fn a_focused_node_means_the_launcher_does_not_hold_the_keyboard() {
    let window = |id, focused| node(id, "con", focused, Vec::new());
    let tree = |workspace_focused, children| {
        let workspace = Node {
            focus: vec![5],
            ..node(4, "workspace", workspace_focused, children)
        };
        Node {
            focus: vec![4],
            ..node(1, "root", false, vec![workspace])
        }
    };

    let recorded_window_focused = tree(false, vec![window(5, true), window(7, false)]);
    assert_eq!(
        launcher_focus(&recorded_window_focused),
        LauncherFocus::NotHeld(Some(5))
    );
    let workspace_focused = tree(true, vec![window(5, false)]);
    assert_eq!(
        launcher_focus(&workspace_focused),
        LauncherFocus::NotHeld(None),
        "a focused workspace is not a held keyboard either"
    );
    let split = node(9, "con", true, vec![window(6, false), window(7, false)]);
    assert_eq!(
        launcher_focus(&tree(false, vec![split])),
        LauncherFocus::NotHeld(None),
        "a focused split container is not a window"
    );
}

#[tokio::test]
async fn every_read_asks_sway_again() {
    let dirs = TestDirs::new();
    let sway = FakeSway::start(&dirs.runtime_dir(), &[]);
    let focus = SwayFocus::new(SwayTarget::Explicit(sway.socket_path().to_owned()));
    assert_eq!(focus.focused_window().await.expect("read"), Some(6));
    sway.focus_without_event(7);
    assert_eq!(focus.focused_window().await.expect("read"), Some(7));
    sway.focus_without_event(4);
    assert_eq!(focus.focused_window().await.expect("read"), None);
}

#[tokio::test]
async fn a_lost_connection_is_replaced_once() {
    let dirs = TestDirs::new();
    let sway = FakeSway::start(&dirs.runtime_dir(), &[]);
    let focus = SwayFocus::new(SwayTarget::Explicit(sway.socket_path().to_owned()));
    focus.focused_window().await.expect("first read");
    sway.close_connections();
    sway.focus_without_event(7);
    assert_eq!(focus.focused_window().await.expect("reconnected"), Some(7));
}

#[tokio::test]
async fn no_sway_is_an_error() {
    let focus = SwayFocus::new(SwayTarget::Explicit(PathBuf::from(
        "/nonexistent/sway-ipc.sock",
    )));
    assert!(focus.focused_window().await.is_err());
}

/// A full accept queue makes `UnixStream::connect` wait. Closing the listener releases it.
struct WedgedAccept {
    listener: Arc<Mutex<Option<UnixListener>>>,
    filler: Option<thread::JoinHandle<()>>,
}

impl Drop for WedgedAccept {
    fn drop(&mut self) {
        self.release();
        if let Some(filler) = self.filler.take() {
            let _ = filler.join();
        }
    }
}

impl WedgedAccept {
    fn release(&self) {
        self.listener
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .take();
    }
}

/// Binds `path` and connects until one more connect waits. That last connect stays
/// blocked in `filler` until [`WedgedAccept::release`].
///
/// Each client stream is dropped right after `connect`: on Linux the pending server-side
/// socket stays in the listener's accept queue until `accept` or `close`, so the filler
/// uses one file descriptor even when `net.core.somaxconn` exceeds `RLIMIT_NOFILE`.
fn wedge_accept_queue(path: &Path) -> WedgedAccept {
    let listener = UnixListener::bind(path).expect("bind wedged socket");
    let count = Arc::new(AtomicUsize::new(0));
    let count_filler = Arc::clone(&count);
    let path = path.to_owned();
    let filler = thread::spawn(move || {
        let mut connected = 0usize;
        while let Ok(stream) = UnixStream::connect(&path) {
            drop(stream);
            connected += 1;
            count_filler.store(connected, Ordering::SeqCst);
        }
    });
    let mut last = 0;
    let mut stable_polls = 0;
    let deadline = Instant::now() + QUEUE_FILL_LIMIT;
    while Instant::now() < deadline && !filler.is_finished() {
        thread::sleep(QUEUE_POLL_INTERVAL);
        let connected = count.load(Ordering::SeqCst);
        if connected > 0 && connected == last {
            stable_polls += 1;
            if stable_polls == QUEUE_STABLE_POLLS {
                break;
            }
        } else {
            stable_polls = 0;
            last = connected;
        }
    }
    assert!(
        stable_polls == QUEUE_STABLE_POLLS && !filler.is_finished(),
        "accept queue did not stay full (held {last})"
    );
    WedgedAccept {
        listener: Arc::new(Mutex::new(Some(listener))),
        filler: Some(filler),
    }
}

/// Discover connects to `swaysock` before it reads the runtime dir. A wedged accept
/// queue must not pin the runtime thread or the focus mutex.
#[tokio::test(flavor = "current_thread")]
async fn a_wedged_swaysock_lookup_does_not_stall_the_runtime() {
    let dirs = TestDirs::new();
    let path = dirs.runtime_dir().join("wedged.sock");
    let wedged = wedge_accept_queue(&path);
    let uid = std::fs::metadata(dirs.runtime_dir())
        .expect("runtime dir")
        .uid();
    let focus = Arc::new(SwayFocus::new(SwayTarget::Discover(EnvSnapshot {
        swaysock: Some(path),
        xdg_runtime_dir: Some(dirs.runtime_dir()),
        uid,
    })));

    let progress = Arc::new(AtomicBool::new(false));
    let lookup_done = Arc::new(AtomicBool::new(false));
    let focus_lookup = Arc::clone(&focus);
    let lookup_flag = Arc::clone(&lookup_done);
    tokio::spawn(async move {
        let _ = focus_lookup.focused_window().await;
        lookup_flag.store(true, Ordering::SeqCst);
    });

    let (done_tx, done_rx) = tokio::sync::oneshot::channel();
    let progress_watch = Arc::clone(&progress);
    let lookup_watch = Arc::clone(&lookup_done);
    let focus_watch = Arc::clone(&focus);
    let listener = Arc::clone(&wedged.listener);
    let runtime = tokio::runtime::Handle::current();
    thread::spawn(move || {
        thread::sleep(LOOKUP_ENTER_WAIT);
        let progress_task = Arc::clone(&progress_watch);
        let _queued = runtime.spawn(async move {
            progress_task.store(true, Ordering::SeqCst);
        });
        thread::sleep(STALL_LIMIT);
        let snap = (
            progress_watch.load(Ordering::SeqCst),
            lookup_watch.load(Ordering::SeqCst),
            focus_watch.connection.try_lock().is_ok(),
        );
        listener
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .take();
        let _ = done_tx.send(snap);
    });

    let (runtime_ran, lookup_finished, mutex_free) = done_rx.await.expect("stall observer");
    assert!(runtime_ran, "socket lookup stalled the runtime");
    assert!(mutex_free, "focus mutex held across the socket lookup");
    assert!(
        !lookup_finished,
        "connect was not wedged; the test proved nothing"
    );
}

#[test]
fn a_focus_error_does_not_show_the_reply() {
    let json = || {
        let error =
            serde_json::from_str::<u64>("\"secret title\"").expect_err("a string is no u64");
        swayconnect_sway::Error::Json(error)
    };
    assert!(
        json().to_string().contains("secret title"),
        "the raw error does not quote the reply; the test proved nothing"
    );
    let shown = FocusError::Sway(json()).to_string();
    assert!(!shown.contains("secret title"), "title leaked: {shown}");
    assert!(shown.contains("line 1"), "the place is lost: {shown}");
}
