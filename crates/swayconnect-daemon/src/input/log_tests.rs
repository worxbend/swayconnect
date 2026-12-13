//! Typed text never reaches the log.

use std::io;
use std::sync::{Arc, Mutex, PoisonError};

use swayconnect_protocol::{InputTarget, InputText};

use super::SinkError;
use super::tests::{Rig, this_device};

const WINDOW: InputTarget = InputTarget::Window(42);

/// A `MakeWriter` that keeps every log line.
#[derive(Clone, Default)]
struct Captured(Arc<Mutex<Vec<u8>>>);

impl io::Write for Captured {
    fn write(&mut self, bytes: &[u8]) -> io::Result<usize> {
        self.0
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .extend_from_slice(bytes);
        Ok(bytes.len())
    }

    fn flush(&mut self) -> io::Result<()> {
        Ok(())
    }
}

/// Another test thread, with no subscriber of its own, meets the `input.text` callsite
/// before this test does.
fn type_on_a_thread_without_a_subscriber() {
    std::thread::spawn(|| {
        let runtime = tokio::runtime::Builder::new_current_thread()
            .enable_all()
            .build()
            .expect("runtime");
        runtime.block_on(async {
            let rig = Rig::new();
            let input = rig.connection(this_device());
            let text = InputText::parse("x").expect("valid text");
            let _ = input.type_text(input.epoch(), WINDOW, &text).await;
        });
    })
    .join()
    .expect("typing thread");
}

#[tokio::test]
async fn typed_text_never_reaches_the_log() {
    let captured = Captured::default();
    let writer = captured.clone();
    let subscriber = tracing_subscriber::fmt()
        .with_max_level(tracing::Level::TRACE)
        .with_ansi(false)
        .with_writer(move || writer.clone())
        .finish();
    let _default = tracing::subscriber::set_default(subscriber);
    // With one dispatcher, tracing-core 0.1 caches a callsite's interest from the default
    // of whichever thread registers it first: a parallel test with no subscriber caches
    // "never" for every thread. A second live dispatcher makes it ask all of them.
    let _second = tracing::Dispatch::new(tracing::subscriber::NoSubscriber::default());
    type_on_a_thread_without_a_subscriber();

    let rig = Rig::new();
    let input = rig.connection(this_device());
    let text = InputText::parse("hunter2 Пароль 😀 swordfish-xyz").expect("valid text");
    input
        .type_text(input.epoch(), WINDOW, &text)
        .await
        .expect("typed");
    rig.scene.focus(Some(41));
    let _ = input.type_text(input.epoch(), WINDOW, &text).await;
    rig.keyboard
        .fail_next(SinkError::Wayland("broken pipe".to_owned()));
    rig.scene.focus(Some(42));
    let _ = input.type_text(input.epoch(), WINDOW, &text).await;

    let logs = String::from_utf8(captured.0.lock().expect("logs").clone()).expect("utf-8");
    assert!(logs.contains("input.text"), "the code logs lengths: {logs}");
    for word in ["hunter2", "Пароль", "😀", "swordfish", "U0068", "U041F"] {
        assert!(!logs.contains(word), "log holds {word:?}: {logs}");
    }
}
