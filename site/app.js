(() => {
  const root = document.documentElement;
  const themeBtn = document.getElementById("theme-toggle");

  function preferredTheme() {
    const saved = localStorage.getItem("swayconnect-theme");
    if (saved === "light" || saved === "dark") return saved;
    return window.matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light";
  }

  function applyTheme(theme) {
    root.setAttribute("data-theme", theme);
    if (themeBtn) {
      themeBtn.setAttribute("aria-label", theme === "dark" ? "Switch to light theme" : "Switch to dark theme");
      themeBtn.textContent = theme === "dark" ? "Light" : "Dark";
    }
  }

  applyTheme(preferredTheme());

  themeBtn?.addEventListener("click", () => {
    const next = root.getAttribute("data-theme") === "dark" ? "light" : "dark";
    localStorage.setItem("swayconnect-theme", next);
    applyTheme(next);
  });

  // Interactive swayconnect remote preview
  const workspaces = [
    {
      num: 1,
      name: "code",
      windows: [
        { id: 101, app: "alacritty", title: "cargo test --workspace", wash: 2, x: 0, y: 0, w: 54, h: 100 },
        { id: 102, app: "firefox", title: "swayconnect · Protocol v1", wash: 5, x: 56, y: 0, w: 44, h: 52 },
        { id: 103, app: "helix", title: "crates/swayconnect-daemon/src/session.rs", wash: 3, x: 56, y: 56, w: 44, h: 44 },
      ],
    },
    {
      num: 2,
      name: "media",
      windows: [
        { id: 201, app: "spotify", title: "Late Night Synthwave", wash: 3, x: 0, y: 0, w: 62, h: 100 },
        { id: 202, app: "pavucontrol", title: "PipeWire Outputs", wash: 4, x: 64, y: 0, w: 36, h: 100 },
      ],
    },
    {
      num: 3,
      name: "chat",
      windows: [
        { id: 301, app: "element", title: "#swaywm:matrix.org", wash: 6, x: 0, y: 0, w: 48, h: 100 },
        { id: 302, app: "thunderbird", title: "Inbox — Release v1.0.0", wash: 1, x: 50, y: 0, w: 50, h: 100 },
      ],
    },
  ];

  const state = {
    activeWs: 1,
    focusedWin: 101,
    fullscreenWin: null,
    floatingWins: new Set(),
    keepAwake: false,
    readOnly: false,
    volume: 42,
    lastOp: "state.subscribe · rev 14",
  };

  const wsStrip = document.getElementById("demo-ws-strip");
  const mapStage = document.getElementById("demo-map-stage");
  const statusPill = document.getElementById("demo-status-pill");
  const statusOp = document.getElementById("demo-last-op");
  const statusFocus = document.getElementById("demo-focus-label");
  const btnFullscreen = document.getElementById("demo-fullscreen");
  const btnFloat = document.getElementById("demo-float");
  const btnAwake = document.getElementById("demo-awake");
  const btnPanic = document.getElementById("demo-panic");
  const volSlider = document.getElementById("demo-volume");
  const volLabel = document.getElementById("demo-volume-label");

  function currentWorkspace() {
    return workspaces.find((ws) => ws.num === state.activeWs) || workspaces[0];
  }

  function currentWindow() {
    const ws = currentWorkspace();
    return ws.windows.find((w) => w.id === state.focusedWin) || ws.windows[0];
  }

  function renderDemo() {
    if (!wsStrip || !mapStage) return;
    const ws = currentWorkspace();
    const win = currentWindow();
    if (win) state.focusedWin = win.id;

    // Status pill
    if (statusPill) {
      statusPill.className = state.readOnly ? "pill pill-coral" : "pill pill-ok";
      statusPill.innerHTML = state.readOnly
        ? '<span class="dot"></span>read_only (SIGUSR1)'
        : '<span class="dot"></span>TLS 1.3 · live';
    }

    // Workspace buttons
    wsStrip.innerHTML = "";
    for (const item of workspaces) {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "ws-btn" + (item.num === state.activeWs ? " is-focused" : "");
      btn.setAttribute("aria-pressed", String(item.num === state.activeWs));
      btn.innerHTML = `<span class="ws-num tabular">${item.num}</span><span class="ws-meta">${item.name} · ${item.windows.length} win</span>`;
      btn.addEventListener("click", () => {
        if (state.readOnly) {
          state.lastOp = "workspace.focus refused: read_only";
          renderDemo();
          return;
        }
        state.activeWs = item.num;
        state.focusedWin = item.windows[0].id;
        state.fullscreenWin = null;
        state.lastOp = `workspace.focus { num: ${item.num} } → ok`;
        renderDemo();
      });
      wsStrip.appendChild(btn);
    }

    // Map tiles
    mapStage.innerHTML = "";
    for (const item of ws.windows) {
      const tile = document.createElement("button");
      tile.type = "button";
      const isFocused = item.id === state.focusedWin;
      const isFs = state.fullscreenWin === item.id;
      const isFloat = state.floatingWins.has(item.id);
      tile.className = "map-tile" + (isFocused ? " is-focused" : "") + (isFloat ? " is-floating" : "");
      tile.disabled = state.readOnly;
      tile.style.background = `var(--wash-${item.wash})`;

      if (isFs) {
        tile.style.left = "0%";
        tile.style.top = "0%";
        tile.style.width = "100%";
        tile.style.height = "100%";
        tile.style.zIndex = "4";
      } else if (isFloat) {
        tile.style.left = "14%";
        tile.style.top = "12%";
        tile.style.width = "72%";
        tile.style.height = "74%";
      } else {
        tile.style.left = `${item.x}%`;
        tile.style.top = `${item.y}%`;
        tile.style.width = `${item.w}%`;
        tile.style.height = `${item.h}%`;
      }

      const tags = [];
      if (isFocused) tags.push("focused");
      if (isFs) tags.push("fullscreen");
      if (isFloat) tags.push("floating");

      tile.innerHTML = `
        <span class="tile-app">${item.app}</span>
        <span class="tile-title">${item.title}</span>
        <span class="tile-badges">${tags.map((t) => `<span class="tile-tag">${t}</span>`).join("")}</span>
      `;
      tile.addEventListener("click", () => {
        if (state.readOnly) return;
        state.focusedWin = item.id;
        state.lastOp = `window.focus { id: ${item.id} } → ok`;
        renderDemo();
      });
      mapStage.appendChild(tile);
    }

    if (btnFullscreen) {
      btnFullscreen.disabled = state.readOnly;
      btnFullscreen.setAttribute("aria-pressed", String(state.fullscreenWin === state.focusedWin));
    }
    if (btnFloat) {
      btnFloat.disabled = state.readOnly;
      btnFloat.setAttribute("aria-pressed", String(state.floatingWins.has(state.focusedWin)));
    }
    if (btnAwake) {
      btnAwake.disabled = state.readOnly;
      btnAwake.setAttribute("aria-pressed", String(state.keepAwake));
      btnAwake.textContent = state.keepAwake ? "Awake · 1h" : "Keep Awake";
    }
    if (btnPanic) {
      btnPanic.textContent = state.readOnly ? "Reset Demo" : "SIGUSR1 Panic";
    }
    if (volSlider) {
      volSlider.disabled = state.readOnly;
      volSlider.value = String(state.volume);
    }
    if (volLabel) {
      volLabel.textContent = `${state.volume}%`;
    }
    if (statusOp) statusOp.textContent = state.lastOp;
    if (statusFocus && win) statusFocus.textContent = `win #${win.id} (${win.app})`;
  }

  btnFullscreen?.addEventListener("click", () => {
    if (state.readOnly) return;
    const on = state.fullscreenWin !== state.focusedWin;
    state.fullscreenWin = on ? state.focusedWin : null;
    state.lastOp = `window.fullscreen { id: ${state.focusedWin}, on: ${on} } → ok`;
    renderDemo();
  });

  btnFloat?.addEventListener("click", () => {
    if (state.readOnly) return;
    const on = !state.floatingWins.has(state.focusedWin);
    if (on) state.floatingWins.add(state.focusedWin);
    else state.floatingWins.delete(state.focusedWin);
    state.lastOp = `window.float { id: ${state.focusedWin}, on: ${on} } → ok`;
    renderDemo();
  });

  btnAwake?.addEventListener("click", () => {
    if (state.readOnly) return;
    state.keepAwake = !state.keepAwake;
    state.lastOp = state.keepAwake
      ? "keep_awake.set { on: true, duration_s: 3600 } → ok"
      : "keep_awake.set { on: false } → ok";
    renderDemo();
  });

  btnPanic?.addEventListener("click", () => {
    state.readOnly = !state.readOnly;
    if (state.readOnly) {
      state.keepAwake = false;
      state.lastOp = "SIGUSR1 received · daemon locked to read_only";
    } else {
      state.lastOp = "daemon restarted · read_only = false";
    }
    renderDemo();
  });

  volSlider?.addEventListener("input", () => {
    if (state.readOnly) return;
    state.volume = Number(volSlider.value);
    state.lastOp = `audio.volume { pct: ${state.volume} } → ok`;
    if (volLabel) volLabel.textContent = `${state.volume}%`;
    if (statusOp) statusOp.textContent = state.lastOp;
  });

  renderDemo();

  // Quick start tabs
  const tabBtns = Array.from(document.querySelectorAll('[role="tab"]'));
  const tabPanels = Array.from(document.querySelectorAll('[role="tabpanel"]'));

  tabBtns.forEach((btn) => {
    btn.addEventListener("click", () => {
      const target = btn.getAttribute("aria-controls");
      tabBtns.forEach((b) => b.setAttribute("aria-selected", String(b === btn)));
      tabPanels.forEach((p) => {
        p.hidden = p.id !== target;
      });
    });
  });

  // Copy buttons
  document.querySelectorAll(".copy-btn").forEach((btn) => {
    btn.addEventListener("click", async () => {
      const code = btn.parentElement?.querySelector("code")?.innerText || "";
      try {
        await navigator.clipboard.writeText(code.trim());
        const prev = btn.textContent;
        btn.textContent = "Copied";
        setTimeout(() => {
          btn.textContent = prev;
        }, 1600);
      } catch {
        btn.textContent = "Select";
      }
    });
  });
})();
