//! The answer to each request, and those that reach past the dispatch table: topic states
//! and their pushes, sway actions, keep awake and lock (`docs/PROTOCOL.md` 8, 17.6 to
//! 17.8), with the audit line of each tier 2 request (`docs/DESIGN.md` 11.8). Slice
//! D-WIRE.2a.

use std::sync::atomic::Ordering;

use swayconnect_protocol::ops::{
    EVENT_STATE_CHANGED, KeepAwake, Operation, TopicState, encode_subscribe_result,
};
use swayconnect_protocol::{ByeCode, ErrorBody, Evt, JsonObject, Message, Req, Res};
use tokio::io::{AsyncRead, AsyncWrite};

use super::feeds::Viewer;
use super::{Flow, Session};
use crate::audit::{Op, Outcome, Record};
use crate::dispatch::{self, Caller, Decision, Topic};
use crate::sway_handle::Action;

impl<S: AsyncRead + AsyncWrite + Unpin> Session<S> {
    /// Answers one request: dispatch decides, then the matching handler runs.
    pub(super) async fn answer(&mut self, request: &Req) -> Flow {
        // Before `read_only`: the panic switch stores it, then bumps the epoch, so a request
        // that reads `false` holds an epoch the switch outdates.
        let epoch = self.input.epoch();
        let caller = Caller {
            security: &self.security,
            device: &self.device_id,
            scopes: &self.scopes,
            is_read_only: self.read_only.load(Ordering::SeqCst),
            features: self.controls.features(),
        };
        let response = match dispatch::decide(&caller, request) {
            Decision::Revoked => return Flow::Bye(ByeCode::Revoked),
            Decision::Refuse(error) => Res::failure(request.id, error),
            Decision::Pong => Res::success(request.id, JsonObject::new()),
            Decision::Subscribe(topics) => {
                let states = self.subscribe(&topics);
                Res::success(request.id, encode_subscribe_result(&states))
            }
            Decision::Icons(hashes) => Res::success(request.id, self.icons(hashes).encode()),
            Decision::Act(action) => self.act(request.id, action).await,
            Decision::KeepAwake(args) => self.keep_awake(request.id, args).await,
            Decision::Lock => self.lock(request.id).await,
            Decision::Audio { device_id, change } => {
                self.audio(request.id, device_id, change).await
            }
            Decision::Media { player_id, command } => {
                self.media(request.id, player_id, command).await
            }
            Decision::Launch { entry_id, number } => {
                self.launch(request.id, &entry_id, number).await
            }
            Decision::OpenLauncher => self.open_launcher(request.id).await,
            Decision::Type { target, text } => {
                self.type_text(request.id, epoch, target, &text).await
            }
            Decision::Key { target, press } => {
                self.press_key(request.id, epoch, target, &press).await
            }
        };
        self.send(Message::Res(response)).await
    }

    /// Follows the topics that are not followed yet and returns each state, in request
    /// order.
    pub(super) fn subscribe(&mut self, topics: &[Topic]) -> Vec<TopicState> {
        let viewer = Viewer {
            device: &self.device_id,
            scopes: &self.scopes,
        };
        topics
            .iter()
            .map(|topic| self.feeds.subscribe(*topic, &viewer))
            .collect()
    }

    /// Sends the newest state of `topic` as `state.changed`.
    pub(super) async fn push(&mut self, topic: Topic) -> Flow {
        let viewer = Viewer {
            device: &self.device_id,
            scopes: &self.scopes,
        };
        let Some(state) = self.feeds.state(topic, &viewer) else {
            return Flow::Continue;
        };
        let event = Evt {
            event: EVENT_STATE_CHANGED.to_owned(),
            data: state.encode(),
        };
        self.send(Message::Evt(event)).await
    }

    /// Hands `action` to the sway half. `window.close` gets an audit line.
    pub(super) async fn act(&self, id: u64, action: Action) -> Res {
        let outcome = self
            .sway
            .act(action)
            .await
            .map_err(|error| dispatch::action_refusal(action, error));
        if let Action::Close(window_id) = action {
            let record = Record {
                targets: vec![window_id],
                ..self.record(Operation::WindowClose, &outcome)
            };
            self.controls.audit.record_or_warn(&record);
        }
        answer(id, outcome.map(|()| JsonObject::new()))
    }

    /// `keep_awake.set`, with its audit line.
    pub(super) async fn keep_awake(&self, id: u64, args: KeepAwake) -> Res {
        let keep_awake = &self.controls.keep_awake;
        let duration_s = match args {
            KeepAwake::On { duration_s } => {
                Some(duration_s.unwrap_or_else(|| keep_awake.view().borrow().default_duration_s))
            }
            KeepAwake::Off => None,
        };
        let outcome = keep_awake
            .set(&self.device_id, args)
            .await
            .map(|result| result.encode())
            .map_err(|error| dispatch::keep_awake_refusal(&error));
        let record = Record {
            duration_s,
            ..self.record(Operation::KeepAwakeSet, &outcome)
        };
        self.controls.audit.record_or_warn(&record);
        answer(id, outcome)
    }

    /// `session.lock`. Tier 1, so no audit line.
    pub(super) async fn lock(&self, id: u64) -> Res {
        // Dispatch offers the op only with a lock command; this is the same check, not a
        // second source of truth.
        let Some(locker) = &self.controls.locker else {
            return Res::failure(id, dispatch::unknown_op());
        };
        let outcome = locker
            .lock()
            .await
            .map(|result| result.encode())
            .map_err(|error| {
                tracing::warn!(%error, "session.lock failed");
                dispatch::lock_refusal(&error)
            });
        answer(id, outcome)
    }

    /// An audit line for `operation` from this device, with the request's outcome.
    pub(super) fn record<T>(&self, operation: Operation, outcome: &Result<T, ErrorBody>) -> Record {
        let outcome = match outcome {
            Ok(_) => Outcome::Ok,
            Err(error) => Outcome::Error(error.code),
        };
        Record::new(
            self.device_id.clone(),
            Some(self.peer),
            Op::Request(operation),
            outcome,
        )
    }
}

pub(super) fn answer(id: u64, outcome: Result<JsonObject, ErrorBody>) -> Res {
    match outcome {
        Ok(result) => Res::success(id, result),
        Err(error) => Res::failure(id, error),
    }
}
