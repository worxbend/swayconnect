# swayconnect task runner.
#
# Every recipe takes one lock, so parallel builds and test runs queue.
# The job count is capped in .cargo/config.toml.

lock := "mkdir -p target && flock -o target/.build.lock"
real_features := "swayconnect-testkit/real-backends,swayconnect-daemon/real-backends"

# Format all workspace crates.
fmt:
    {{ lock }} cargo fmt --all

# Check formatting without changing files.
fmt-check:
    {{ lock }} cargo fmt --all -- --check

# Type-check one crate, or the workspace when no crate is named.
check crate="":
    {{ lock }} cargo check {{ if crate == "" { "--workspace" } else { "-p " + crate } }} --all-targets

# Clippy with warnings as errors, for one crate or the workspace.
lint crate="":
    {{ lock }} cargo clippy {{ if crate == "" { "--workspace" } else { "-p " + crate } }} --all-targets -- -D warnings

# Tests of one crate, or of the workspace. Extra arguments go to cargo test.
# The CLI end-to-end tests start the daemon binary, which cargo builds only in a workspace run.
test crate="" *args:
    {{ if crate == "swayconnect-cli" { lock + " cargo build -p swayconnect-daemon --bin swayconnectd --locked" } else { "true" } }}
    {{ lock }} cargo test {{ if crate == "" { "--workspace" } else { "-p " + crate } }} --locked {{ args }}

# Build rustdoc across the workspace with warnings as errors.
doc:
    {{ lock }} env RUSTDOCFLAGS="-D warnings" cargo doc --workspace --no-deps --locked

# Licenses, advisories, bans, sources.
deny:
    {{ lock }} cargo deny check

# The full gate.
ci: fmt-check lint doc test deny

# Real-backend tests (tests/real_*.rs) in a sealed session of real sway, PipeWire, foot and
# fuzzel: clippy, then the tests with one test thread. Not in `ci`.
real:
    {{ lock }} cargo clippy -p swayconnect-testkit -p swayconnect-daemon --all-targets --features {{ real_features }} -- -D warnings
    {{ lock }} cargo test -p swayconnect-testkit -p swayconnect-daemon --locked --features {{ real_features }} --test 'real_*' -- --test-threads=1

# A sealed session for a manual walk: prints its environment as
# `export` lines and runs until stdin ends. Only the build takes the lock.
sealed-session *args:
    {{ lock }} cargo build -p swayconnect-testkit --features swayconnect-testkit/real-backends --example sealed_session --locked
    target/debug/examples/sealed_session {{ args }}
