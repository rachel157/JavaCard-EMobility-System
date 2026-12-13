(() => {
  "use strict";

  const $ = (id) => document.getElementById(id);
  const syncChannel = typeof BroadcastChannel !== "undefined" ? new BroadcastChannel("emobility-kiosk-sync") : null;
  let appState = null;
  let adminData = { currentUid: "", currentCardRecord: null, cards: [] };
  let apduVisible = true;
  let lastIssuedBanner = null;

  function genRandomPukStr() {
    return String(Math.floor(10000000 + Math.random() * 90000000));
  }

  function escapeHtml(s) {
    return String(s || "").replace(/[&<>"']/g, (c) => ({
      "&": "&amp;", "<": "&lt;", ">": "&gt;", "\"": "&quot;", "'": "&#39;"
    }[c]));
  }

  function setStatus(el, dotClass, text) {
    el.innerHTML = `<span class="dot ${dotClass}"></span>${escapeHtml(text)}`;
  }

  function toast(msg, isErr) {
    const el = $("toastMsg");
    if (!msg) {
      el.classList.add("hidden");
      return;
    }
    el.textContent = msg;
    el.className = "toast-msg " + (isErr ? "toast-err" : "toast-ok");
  }

  async function api(method, path, body) {
    const opts = {
      method,
      headers: { "X-Kiosk-Side": "admin" }
    };
    if (body !== undefined) {
      opts.headers["Content-Type"] = "application/json; charset=UTF-8";
      opts.body = JSON.stringify(body);
    }
    const r = await fetch(path, opts);
    const json = await r.json();
    loadTraces();
    if (!json.ok) {
      throw new Error(json.error || "Thao tác không thành công");
    }
    if (method === "POST" && syncChannel && path !== "/api/traces/clear") {
      syncChannel.postMessage({ from: "admin", path });
    }
    return json.data;
  }

  async function loadTraces() {
    try {
      const r = await fetch("/api/traces");
      const json = await r.json();
      if (!json.ok) return;
      const list = json.data || [];
      $("btnToggleApdu").textContent = (apduVisible ? "Ẩn APDU Log" : "Hiện APDU Log") + (list.length ? ` (${list.length})` : "");
      const box = $("traceList");
      if (!list.length) {
        box.innerHTML = `<div class="muted" style="text-align:center;padding:24px;">Chưa có lệnh APDU nào.</div>`;
        return;
      }
      box.innerHTML = list.map((t) => `
        <div class="trace-row">
          <div class="trace-top">
            <span class="trace-name">${t.side ? `[${t.side === "admin" ? "Admin" : "Khách"}] ` : ""}${escapeHtml(t.name)}</span>
            <span class="trace-meta">
              <span class="sw-badge ${t.sw === "9000" ? "sw-ok" : "sw-err"}">${t.sw}</span>
              <span class="trace-ms">${t.ms}ms</span>
            </span>
          </div>
          <div class="trace-hex"><strong>C:</strong> ${escapeHtml(t.cmdHex)}</div>
          ${t.respHex ? `<div class="trace-hex"><strong>R:</strong> ${escapeHtml(t.respHex)}</div>` : ""}
        </div>
      `).join("");
    } catch (ignored) {}
  }

  async function loadAll() {
    try {
      const [st, adm] = await Promise.all([
        api("GET", "/api/state"),
        api("GET", "/api/admin/cards")
      ]);
      appState = st;
      adminData = adm;
      render();
    } catch (e) {
      toast(e.message, true);
    }
  }

  function render() {
    if (!appState) return;
    const { mode, connected, blockedBy, readers, simCards, activeSlotId, card } = appState;
    const lockedByCustomer = blockedBy === "customer";

    $("modeSelect").value = mode;
    $("modeSelect").disabled = false;
    const simSel = $("simCardSelect");
    const rSel = $("readerSelect");
    simSel.disabled = false;
    rSel.disabled = false;
    if (mode === "sim") {
      rSel.classList.add("hidden");
      const list = simCards || [];
      if (list.length > 0) {
        simSel.classList.remove("hidden");
        simSel.innerHTML = list.map((s) =>
          `<option value="${escapeHtml(s.slotId)}">${escapeHtml(s.label)}</option>`
        ).join("");
        if (activeSlotId) simSel.value = activeSlotId;
      } else {
        simSel.classList.add("hidden");
      }
    } else {
      simSel.classList.add("hidden");
      rSel.classList.remove("hidden");
      rSel.innerHTML = (readers && readers.length)
        ? readers.map((r) => `<option value="${escapeHtml(r)}">${escapeHtml(r)}</option>`).join("")
        : `<option value="">(Không tìm thấy đầu đọc)</option>`;
    }

    $("btnConnect").classList.toggle("hidden", !!connected);
    $("btnConnect").disabled = lockedByCustomer;
    $("btnDisconnect").classList.toggle("hidden", !connected);
    $("btnAdminBlank").disabled = false;
    $("btnInitSample").disabled = false;

    if (lockedByCustomer) {
      setStatus($("stConn"), "dot-warn", "Đang cắm ở Khách hàng");
    } else {
      setStatus(
        $("stConn"),
        connected ? "dot-ok" : "dot-muted",
        connected ? "Đã cắm thẻ" : "Chưa cắm thẻ"
      );
    }

    $("admBlockedBox").classList.toggle("hidden", !lockedByCustomer);
    $("admUnconnectedBox").classList.toggle("hidden", lockedByCustomer || !!connected);

    if (lockedByCustomer) {
      $("stUid").textContent = "—";
      setStatus($("stCardState"), "dot-warn", "Đang dùng ở Trạm Khách");
      $("stPukTries").textContent = "—";

      $("admCardBadge").textContent = "Đang dùng ở Trạm Khách";
      $("admUidDisp").textContent = "—";
      $("admStateDisp").textContent = "Đang cắm tại Trạm Khách hàng";
      $("admTierDisp").textContent = "—";
      $("admPukTriesDisp").textContent = "—";

      $("adminIssueBox").classList.add("hidden");
      $("adminManageBox").classList.add("hidden");
    } else if (!connected || !card) {
      $("stUid").textContent = "—";
      setStatus($("stCardState"), "dot-muted", "—");
      $("stPukTries").textContent = "—";

      $("admCardBadge").textContent = "Chưa cắm thẻ";
      $("admUidDisp").textContent = "—";
      $("admStateDisp").textContent = "Chưa kết nối";
      $("admTierDisp").textContent = "—";
      $("admPukTriesDisp").textContent = "—";

      $("adminIssueBox").classList.add("hidden");
      $("adminManageBox").classList.add("hidden");
    } else if (!card.isIssued) {
      $("stUid").textContent = "(Phôi trắng)";
      setStatus($("stCardState"), "dot-warn", "Chưa phát hành");
      $("stPukTries").textContent = "5 / 5 lượt";

      $("admCardBadge").textContent = "Phôi trắng mới";
      $("admUidDisp").textContent = "(Sẽ tự sinh khi phát hành)";
      $("admStateDisp").textContent = "Chưa phát hành";
      $("admTierDisp").textContent = "—";
      $("admPukTriesDisp").textContent = "5 / 5 lượt";

      $("adminIssueBox").classList.remove("hidden");
      $("adminManageBox").classList.add("hidden");
      if (!$("admIssuePuk").value.trim()) {
        $("admIssuePuk").value = genRandomPukStr();
      }
    } else {
      $("stUid").textContent = card.cardUid || "—";
      if (card.pinLocked) {
        setStatus($("stCardState"), "dot-danger", "Bị khóa PIN");
      } else if (!card.hasPin) {
        setStatus($("stCardState"), "dot-warn", "Chờ khách đặt PIN");
      } else {
        setStatus($("stCardState"), "dot-ok", "Đang hoạt động");
      }
      $("stPukTries").textContent = `${card.pukTries} / 5 lượt`;

      $("admCardBadge").textContent = card.pinLocked ? "Đang bị khóa PIN" : (card.hasPin ? "Đã kích hoạt" : "Chờ khách đặt PIN");
      $("admUidDisp").textContent = card.cardUid || "—";
      $("admStateDisp").textContent = card.pinLocked
        ? "Khóa PIN (0/3 lượt)"
        : (card.hasPin ? `Hoạt động (${card.pinTries}/3 PIN)` : "Đã phát hành — Chờ khách đặt PIN");
      $("admTierDisp").textContent = `${card.tierName} (-${card.discountPercent}%)`;
      $("admPukTriesDisp").textContent = `${card.pukTries} / 5 lượt`;

      $("adminIssueBox").classList.add("hidden");
      $("adminManageBox").classList.remove("hidden");

      $("admUpdateTier").value = String(card.tier);
      $("btnAdmUnblock").disabled = !card.hasPin || !!card.pukLocked;

      const rec = adminData && adminData.currentCardRecord;
      if (rec) {
        $("admLookupBanner").classList.remove("hidden");
        $("admLookupText").textContent = `Khớp thẻ ${rec.cardUid}: ${rec.fullName} (${rec.customerId}) — PUK riêng: ${rec.puk}`;
      } else {
        $("admLookupBanner").classList.add("hidden");
      }
    }

    const banner = $("adminIssuedBanner");
    if (!lockedByCustomer && lastIssuedBanner && connected && card && card.cardUid === lastIssuedBanner.cardUid) {
      banner.classList.remove("hidden");
      $("issuedUidDisp").textContent = lastIssuedBanner.cardUid;
      $("issuedOwnerDisp").textContent = `${lastIssuedBanner.fullName} (${lastIssuedBanner.customerId}) · ${lastIssuedBanner.tierName}`;
      $("issuedPukDisp").textContent = lastIssuedBanner.puk;
    } else {
      banner.classList.add("hidden");
    }

    const tbody = $("adminCardTableBody");
    const list = (adminData && adminData.cards) || [];
    const curUid = (!lockedByCustomer && connected && card && card.cardUid) ? card.cardUid : "";
    if (!list.length) {
      tbody.innerHTML = `<tr><td colspan="7" class="muted" style="text-align:center;">Chưa có thẻ nào được phát hành.</td></tr>`;
    } else {
      tbody.innerHTML = list.map((c) => {
        const active = curUid && c.cardUid === curUid;
        const heldByCust = c.heldBySide === "customer";
        const pinTries = c.pinTries != null ? Number(c.pinTries) : 3;
        let pinStatusHtml;
        if (c.pinLocked) {
          pinStatusHtml = `<span class="status-val"><span class="dot dot-danger"></span>Bị khóa PIN (0/3)</span>`;
        } else if (c.hasPin === false) {
          pinStatusHtml = `<span class="status-val"><span class="dot dot-warn"></span>Chờ đặt PIN</span>`;
        } else {
          pinStatusHtml = `<span class="status-val"><span class="dot dot-ok"></span>Hoạt động (${pinTries}/3)</span>`;
        }
        let actionHtml = `<span class="muted">Phiên cũ</span>`;
        if (active) {
          actionHtml = `<button type="button" class="btn btn-outline btn-sm btn-use-puk" data-puk="${escapeHtml(c.puk)}">Điền PUK</button>`;
        } else if (heldByCust) {
          actionHtml = `<span class="muted">Đang cắm ở Khách</span>`;
        } else if (c.inTray) {
          actionHtml = `<button type="button" class="btn btn-primary btn-sm btn-plug-sim" data-uid="${escapeHtml(c.cardUid)}">Cắm thẻ này</button>`;
        }
        return `
          <tr class="${active ? "row-active" : ""}">
            <td>
              <span class="uid-chip">
                <code>${escapeHtml(c.cardUid)}</code>
                ${active ? `<span class="tag-plugged">Đang cắm</span>` : ""}
              </span>
            </td>
            <td><code>${escapeHtml(c.customerId)}</code></td>
            <td>${escapeHtml(c.fullName)}</td>
            <td>${escapeHtml(c.tierName)}</td>
            <td>${pinStatusHtml}</td>
            <td><code>${escapeHtml(c.puk)}</code></td>
            <td>${actionHtml}</td>
          </tr>
        `;
      }).join("");
    }

    const fleetBody = $("adminFleetTableBody");
    const fleetList = (adminData && adminData.fleet) || (appState && appState.fleet) || [];
    if (!fleetList.length) {
      fleetBody.innerHTML = `<tr><td colspan="5" class="muted" style="text-align:center;">Chưa có dữ liệu xe tại trạm.</td></tr>`;
    } else {
      fleetBody.innerHTML = fleetList.map((v) => {
        const rented = v.status === "rented";
        const holderDisp = rented
          ? `${v.rentedByName ? escapeHtml(v.rentedByName) + " · " : ""}<code>${escapeHtml(v.rentedByUid || "—")}</code>`
          : `<span class="muted">—</span>`;
        return `
          <tr>
            <td><code>${escapeHtml(v.vehicleId)}</code></td>
            <td>${escapeHtml(v.model)}</td>
            <td><code>${escapeHtml(v.batterySerial)}</code> (${v.batterySoc}%)</td>
            <td><span class="status-val"><span class="dot ${rented ? "dot-warn" : "dot-ok"}"></span>${rented ? "Đang thuê" : "Sẵn sàng"}</span></td>
            <td>${holderDisp}</td>
          </tr>
        `;
      }).join("");
    }
  }

  $("btnToggleApdu").addEventListener("click", () => {
    apduVisible = !apduVisible;
    $("workspace").classList.toggle("apdu-hidden", !apduVisible);
    loadTraces();
  });

  $("btnClearTraces").addEventListener("click", async () => {
    await api("POST", "/api/traces/clear", {});
    loadTraces();
  });

  $("modeSelect").addEventListener("change", async (e) => {
    try {
      appState = await api("POST", "/api/card/mode", { mode: e.target.value });
      adminData = await api("GET", "/api/admin/cards");
      toast("Đã chuyển sang chế độ " + (e.target.value === "sim" ? "Thẻ ảo mô phỏng" : "Đầu đọc thẻ vật lý"), false);
      render();
    } catch (err) { toast(err.message, true); }
  });

  $("simCardSelect").addEventListener("change", async (e) => {
    try {
      lastIssuedBanner = null;
      appState = await api("POST", "/api/card/select-sim", { slotId: e.target.value });
      adminData = await api("GET", "/api/admin/cards");
      toast("Đã cắm thẻ từ khay mô phỏng", false);
      render();
    } catch (err) {
      toast(err.message, true);
      loadAll();
    }
  });

  async function connectCard() {
    try {
      appState = await api("POST", "/api/card/connect", { reader: $("readerSelect").value || null });
      adminData = await api("GET", "/api/admin/cards");
      toast("Đã cắm thẻ thành công", false);
      render();
    } catch (err) { toast(err.message, true); }
  }
  $("btnConnect").addEventListener("click", connectCard);
  $("btnAdmConnect").addEventListener("click", connectCard);

  $("btnDisconnect").addEventListener("click", async () => {
    try {
      appState = await api("POST", "/api/card/disconnect", {});
      adminData = await api("GET", "/api/admin/cards");
      toast("Đã rút thẻ", false);
      render();
    } catch (err) { toast(err.message, true); }
  });

  function clearIssueForm() {
    $("admCid").value = "";
    $("admName").value = "";
    $("admDob").value = "";
    $("admCccd").value = "";
    $("admTier").value = "0";
    $("admIssuePuk").value = genRandomPukStr();
  }

  async function resetBlank() {
    try {
      lastIssuedBanner = null;
      appState = await api("POST", "/api/card/reset", {});
      adminData = await api("GET", "/api/admin/cards");
      clearIssueForm();
      $("admUnblockPuk").value = "";
      $("admTierPuk").value = "";
      toast("Đã lắp phôi thẻ trắng mới — sẵn sàng khai báo thông tin & phát hành", false);
      render();
    } catch (err) { toast(err.message, true); }
  }
  $("btnAdminBlank").addEventListener("click", resetBlank);
  $("btnAdmNewBlank").addEventListener("click", resetBlank);

  $("btnInitSample").addEventListener("click", async () => {
    try {
      lastIssuedBanner = null;
      appState = await api("POST", "/api/card/sample", {});
      adminData = await api("GET", "/api/admin/cards");
      toast("Đã nạp thẻ mẫu (PIN: 123456, Hạng Vé tháng)", false);
      render();
    } catch (err) { toast(err.message, true); }
  });

  $("btnGenRandomPuk").addEventListener("click", () => {
    $("admIssuePuk").value = genRandomPukStr();
  });

  $("formAdminIssue").addEventListener("submit", async (e) => {
    e.preventDefault();
    try {
      const res = await api("POST", "/api/admin/issue", {
        customerId: $("admCid").value.trim(),
        tier: Number($("admTier").value),
        fullName: $("admName").value.trim(),
        dob: $("admDob").value.trim(),
        idNumber: $("admCccd").value.trim(),
        puk: $("admIssuePuk").value.trim()
      });
      lastIssuedBanner = res.issued;
      appState = res.state;
      adminData = res.admin;
      clearIssueForm();
      toast(`Đã phát hành thẻ ${res.issued.cardUid} — mời khách hàng tự đặt PIN tại Kiosk`, false);
      render();
    } catch (err) { toast(err.message, true); }
  });

  function fillAdminPuk(puk) {
    $("admUnblockPuk").value = puk;
    $("admTierPuk").value = puk;
    toast("Đã điền mã PUK " + puk + " vào khung mở khóa & đổi hạng", false);
  }

  $("btnFillMatchedPuk").addEventListener("click", () => {
    if (adminData && adminData.currentCardRecord) {
      fillAdminPuk(adminData.currentCardRecord.puk);
    }
  });

  $("adminCardTableBody").addEventListener("click", async (e) => {
    const pukBtn = e.target.closest(".btn-use-puk");
    if (pukBtn) {
      fillAdminPuk(pukBtn.dataset.puk);
      return;
    }
    const plugBtn = e.target.closest(".btn-plug-sim");
    if (plugBtn) {
      try {
        lastIssuedBanner = null;
        appState = await api("POST", "/api/card/select-sim", { cardUid: plugBtn.dataset.uid });
        adminData = await api("GET", "/api/admin/cards");
        toast("Đã cắm thẻ " + plugBtn.dataset.uid + " vào đầu đọc", false);
        render();
      } catch (err) { toast(err.message, true); }
    }
  });

  $("formAdmUnblock").addEventListener("submit", async (e) => {
    e.preventDefault();
    try {
      const res = await api("POST", "/api/admin/unblock", {
        puk: $("admUnblockPuk").value.trim()
      });
      appState = res.state;
      adminData = res.admin;
      $("admUnblockPuk").value = "";
      toast("Đã mở khóa thẻ — khách hàng có thể tự đặt lại PIN mới tại Kiosk", false);
      render();
    } catch (err) {
      toast(err.message, true);
      await loadAll();
    }
  });

  $("formAdmTier").addEventListener("submit", async (e) => {
    e.preventDefault();
    try {
      const res = await api("POST", "/api/admin/tier", {
        tier: Number($("admUpdateTier").value),
        puk: $("admTierPuk").value.trim()
      });
      appState = res.state;
      adminData = res.admin;
      $("admTierPuk").value = "";
      toast("Đã cập nhật hạng thẻ cho khách hàng", false);
      render();
    } catch (err) {
      toast(err.message, true);
      await loadAll();
    }
  });

  if (syncChannel) {
    syncChannel.addEventListener("message", (ev) => {
      if (ev.data && ev.data.from !== "admin") {
        loadAll();
        loadTraces();
      }
    });
  }

  window.addEventListener("focus", () => {
    loadAll();
    loadTraces();
  });

  loadAll();
  loadTraces();
})();
