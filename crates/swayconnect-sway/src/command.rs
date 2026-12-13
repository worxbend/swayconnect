//! The only place that builds sway command text (`docs/DESIGN.md` 4.4 and 11.4).
//!
//! A command holds integers, booleans and members of closed enums defined here.
//! No string of any origin can enter it.

use crate::types::{Node, WorkspaceInfo};

/// A workspace number sway is asked to focus or move a window to: 0 to 999.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct WorkspaceNumber(u16);

impl WorkspaceNumber {
    pub const MAX: u16 = 999;

    /// `None` when `number` is above [`WorkspaceNumber::MAX`].
    pub fn new(number: u16) -> Option<WorkspaceNumber> {
        (number <= Self::MAX).then_some(WorkspaceNumber(number))
    }

    pub fn get(self) -> u16 {
        self.0
    }
}

/// The layouts `[con_id=N] layout <kind>` may set on a window's parent container.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum LayoutKind {
    SplitH,
    SplitV,
    Tabbed,
    Stacking,
}

impl LayoutKind {
    fn sway_name(self) -> &'static str {
        match self {
            LayoutKind::SplitH => "splith",
            LayoutKind::SplitV => "splitv",
            LayoutKind::Tabbed => "tabbed",
            LayoutKind::Stacking => "stacking",
        }
    }
}

/// Every command this project can send to sway.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Command {
    FocusWorkspace(WorkspaceNumber),
    FocusWindow {
        con_id: u64,
    },
    EnableFullscreen {
        con_id: u64,
    },
    DisableFullscreen {
        con_id: u64,
    },
    MoveToWorkspace {
        con_id: u64,
        number: WorkspaceNumber,
    },
    Floating {
        con_id: u64,
        enabled: bool,
    },
    Layout {
        con_id: u64,
        kind: LayoutKind,
    },
    MoveScratchpad {
        con_id: u64,
    },
    /// `con_id` is a window of the scratchpad.
    ScratchpadShow {
        con_id: u64,
    },
    Kill {
        con_id: u64,
    },
    /// The one fixed command with no variable: wakes every output (keep awake).
    OutputsPowerOn,
}

impl Command {
    /// One sway command, never a `;` or `,` list.
    ///
    /// A workspace command uses the canonical decimal of its number.
    /// [`number_is_addressable`] says whether that decimal may be sent.
    pub(crate) fn render(self) -> String {
        match self {
            Command::FocusWorkspace(number) => focus_line(number),
            Command::FocusWindow { con_id } => format!("[con_id={con_id}] focus"),
            Command::EnableFullscreen { con_id } => format!("[con_id={con_id}] fullscreen enable"),
            Command::DisableFullscreen { con_id } => {
                format!("[con_id={con_id}] fullscreen disable")
            }
            Command::MoveToWorkspace { con_id, number } => move_line(con_id, number),
            Command::Floating { con_id, enabled } => floating_line(con_id, enabled),
            Command::Layout { con_id, kind } => {
                format!("[con_id={con_id}] layout {}", kind.sway_name())
            }
            Command::MoveScratchpad { con_id } => move_scratchpad_line(con_id),
            Command::ScratchpadShow { con_id } => scratchpad_show_line(con_id),
            Command::Kill { con_id } => format!("[con_id={con_id}] kill"),
            Command::OutputsPowerOn => "output * power on".to_owned(),
        }
    }

    /// [`render`](Self::render) aimed at `con_id`, which may be the floating root.
    pub(crate) fn render_at(self, con_id: u64) -> String {
        match self {
            Command::Floating { enabled, .. } => floating_line(con_id, enabled),
            Command::MoveScratchpad { .. } => move_scratchpad_line(con_id),
            other => other.render(),
        }
    }
}

fn focus_line(number: WorkspaceNumber) -> String {
    format!("workspace --no-auto-back-and-forth number {}", number.get())
}

fn move_line(con_id: u64, number: WorkspaceNumber) -> String {
    format!(
        "[con_id={con_id}] move --no-auto-back-and-forth container to workspace number {}",
        number.get()
    )
}

fn floating_line(con_id: u64, enabled: bool) -> String {
    let state = if enabled { "enable" } else { "disable" };
    format!("[con_id={con_id}] floating {state}")
}

fn move_scratchpad_line(con_id: u64) -> String {
    format!("[con_id={con_id}] move scratchpad")
}

fn scratchpad_show_line(con_id: u64) -> String {
    format!("[con_id={con_id}] scratchpad show")
}

/// Whether `workspace number N`, with the canonical decimal of `N`, may be sent.
///
/// Sway's IPC `num` is `strtoll` of the name, but `workspace_by_number` compares the
/// command's digits to the name and then requires the next character not be a digit.
/// `number 1` does not match `01`, and sway creates a workspace named `1`.
///
/// When any workspace has this IPC number, the decimal may be sent only if every such
/// name starts with it and the next character is not a digit. When none has the number,
/// the decimal creates a workspace.
pub(crate) fn number_is_addressable(number: WorkspaceNumber, workspaces: &[WorkspaceInfo]) -> bool {
    workspaces
        .iter()
        .filter(|workspace| workspace.num == Some(i64::from(number.get())))
        .all(|workspace| {
            workspace
                .name
                .as_deref()
                .is_some_and(|name| workspace_name_matches(number, name))
        })
}

/// `workspace number N` selects `name`: the name starts with the decimal of `N` and the
/// next character is not a digit. This is sway's `_workspace_by_number`.
pub fn workspace_name_matches(number: WorkspaceNumber, name: &str) -> bool {
    let decimal = number.get().to_string();
    let Some(rest) = name.strip_prefix(decimal.as_str()) else {
        return false;
    };
    rest.bytes()
        .next()
        .is_none_or(|byte| !byte.is_ascii_digit())
}

/// Where a `floating` or `move scratchpad` command may be aimed.
///
/// Sway climbs to the floating root and applies the change there, so one leaf of a
/// floating split tiles or hides every sibling. The command is sent only for the root,
/// and only when that root has no other window.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(crate) enum ContainerTarget {
    Send(u64),
    Group,
    Absent,
}

pub(crate) fn container_target(tree: &Node, con_id: u64) -> ContainerTarget {
    let Some(found) = locate(tree, con_id) else {
        return ContainerTarget::Absent;
    };
    match found.floating_root {
        None => ContainerTarget::Send(con_id),
        Some(root) if window_count(root) > 1 => ContainerTarget::Group,
        Some(root) => ContainerTarget::Send(root.id),
    }
}

/// Whether `scratchpad show` would hide the container.
///
/// The command toggles: a container already on the focused workspace is hidden, and
/// sway still reports success. Hidden means output `__i3` and workspace `__i3_scratch`,
/// the same place the published scratchpad list is drawn from.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(crate) enum ScratchpadPlace {
    Hidden,
    Visible,
    Absent,
}

const INTERNAL_OUTPUT: &str = "__i3";
const SCRATCHPAD_WORKSPACE: &str = "__i3_scratch";
const OUTPUT_TYPE: &str = "output";
const WORKSPACE_TYPE: &str = "workspace";

pub(crate) fn scratchpad_place(tree: &Node, con_id: u64) -> ScratchpadPlace {
    let Some(found) = locate(tree, con_id) else {
        return ScratchpadPlace::Absent;
    };
    let hidden =
        found.output == Some(INTERNAL_OUTPUT) && found.workspace == Some(SCRATCHPAD_WORKSPACE);
    if hidden {
        ScratchpadPlace::Hidden
    } else {
        ScratchpadPlace::Visible
    }
}

#[derive(Clone, Copy)]
struct Located<'a> {
    floating_root: Option<&'a Node>,
    output: Option<&'a str>,
    workspace: Option<&'a str>,
}

fn locate(tree: &Node, con_id: u64) -> Option<Located<'_>> {
    fn walk<'a>(node: &'a Node, con_id: u64, above: Located<'a>) -> Option<Located<'a>> {
        let here = Located {
            floating_root: above.floating_root,
            output: if node.node_type == OUTPUT_TYPE {
                node.name.as_deref()
            } else {
                above.output
            },
            workspace: if node.node_type == WORKSPACE_TYPE {
                node.name.as_deref()
            } else {
                above.workspace
            },
        };
        if node.id == con_id {
            return Some(here);
        }
        for child in &node.nodes {
            if let Some(found) = walk(child, con_id, here) {
                return Some(found);
            }
        }
        for child in &node.floating_nodes {
            let under = Located {
                floating_root: here.floating_root.or(Some(child)),
                ..here
            };
            if let Some(found) = walk(child, con_id, under) {
                return Some(found);
            }
        }
        None
    }
    walk(
        tree,
        con_id,
        Located {
            floating_root: None,
            output: None,
            workspace: None,
        },
    )
}

fn window_count(node: &Node) -> usize {
    let here = usize::from(is_client_leaf(node));
    let nested: usize = node
        .nodes
        .iter()
        .chain(&node.floating_nodes)
        .map(window_count)
        .sum();
    here + nested
}

fn is_client_leaf(node: &Node) -> bool {
    let container = node.node_type == "con" || node.node_type == "floating_con";
    let client = node.app_id.is_some() || node.pid.is_some() || node.window.is_some();
    let leaf = node.nodes.is_empty() && node.floating_nodes.is_empty();
    container && client && leaf
}

#[cfg(test)]
mod tests;
