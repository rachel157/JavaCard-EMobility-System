(() => {
  "use strict";

  const $ = (id) => document.getElementById(id);
  let appState = null;
  let activeTab = "tabPinInfo";
  let activeSubTab = "subPanelInfo";
  let apduVisible = true;
  let selectedSimMinutes = -1;
  let lastReceipt = null;

  function formatVnd(n) {
    return Number(n || 0).toLocaleString("vi-VN") + " đ";
  }

  function formatTs(sec) {
    if (!sec) return "—";
    const d = new Date(Number(sec) * 1000);
    return d.toLocaleString("vi-VN") + ` (${sec})`;
  }

  function formatDuration(sec) {
    const s = Number(sec || 0);
    const h = Math.floor(s / 3600);
    const m = Math.floor((s % 3600) / 60);
    const r = s % 60;
    const parts = [];
    if (h > 0) parts.push(`${h} giờ`);
    if (m > 0) parts.push(`${m} phút`);
    if (r > 0 || parts.length === 0) parts.push(`${r} giây`);
    return `${parts.join(" ")} (${s}s)`;
  }

  function utf8Bytes(s) {
    return new TextEncoder().encode(s || "").length;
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
    const opts = { method, headers: {} };
    if (body !== undefined) {
      opts.headers["Content-Type"] = "application/json; charset=UTF-8";
      opts.body = JSON.stringify(body);
    }
    const r = await fetch(path, opts);
    const json = await r.json();
    loadTraces();
    if (!json.ok) {
      const sw = json.sw ? ` [SW=${json.sw}]` : "";
      throw new Error((json.error || "Lỗi thao tác") + sw);
    }
    return json.data;
  }

  async function loadState() {
    try {
      appState = await api("GET", "/api/state");
      render();
    } catch (e) {
      toast(e.message, true);
    }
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
            <span class="trace-name">${escapeHtml(t.name)}</span>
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

  function render() {
    if (!appState) return;
    const { mode, connected, readers, card, info } = appState;

    $("modeSelect").value = mode;
    const rSel = $("readerSelect");
    if (mode === "pcsc") {
      rSel.classList.remove("hidden");
      rSel.innerHTML = (readers && readers.length)
        ? readers.map((r) => `<option value="${escapeHtml(r)}">${escapeHtml(r)}</option>`).join("")
        : `<option value="">(Không tìm thấy đầu đọc)</option>`;
    } else {
      rSel.classList.add("hidden");
    }

    $("btnConnect").classList.toggle("hidden", !!connected);
    $("btnDisconnect").classList.toggle("hidden", !connected);

    // Status strip cells
    setStatus(
      $("stConn"),
      connected ? "dot-ok" : "dot-muted",
      connected ? (mode === "sim" ? "Đã cắm (jCardSim)" : "Đã cắm (PC/SC)") : "Chưa cắm thẻ"
    );

    if (!connected || !card) {
      setStatus($("stPin"), "dot-muted", "—");
      setStatus($("stAuth"), "dot-muted", "Chưa kết nối");
      setStatus($("stInfo"), "dot-muted", "—");
      setStatus($("stRental"), "dot-muted", "—");
    } else {
      if (!card.hasPin) {
        setStatus($("stPin"), "dot-warn", "Chưa tạo");
      } else if (card.pinLocked) {
        setStatus($("stPin"), "dot-danger", "Đã khóa (0/3)");
      } else {
        setStatus($("stPin"), "dot-ok", `Còn ${card.pinTries}/3 lượt`);
      }

      setStatus($("stAuth"), card.authenticated ? "dot-ok" : "dot-muted",
        card.authenticated ? "Đã xác thực" : "Chưa đăng nhập");

      setStatus($("stInfo"), card.hasInfo ? "dot-ok" : "dot-muted",
        card.hasInfo ? `Đã lưu (${card.tierName})` : "Chưa có hồ sơ");

      if (card.renting) {
        const veh = appState.rental && appState.rental.vehicleId ? appState.rental.vehicleId : "Xe điện";
        setStatus($("stRental"), "dot-warn", `Đang thuê (${veh})`);
      } else {
        setStatus($("stRental"), "dot-ok", "Rảnh");
      }
    }

    // Main tab views
    document.querySelectorAll(".nav-tab").forEach((b) => b.classList.toggle("active", b.dataset.tab === activeTab));
    document.querySelectorAll(".tab-view").forEach((v) => v.classList.toggle("hidden", v.id !== activeTab));

    // Inside Tab 1
    $("boxUnconnected").classList.toggle("hidden", !!connected);
    $("boxCreatePin").classList.toggle("hidden", !connected || !card || card.hasPin);
    $("boxVerifyPin").classList.toggle("hidden", !connected || !card || !card.hasPin || card.authenticated);
    $("boxAuthenticated").classList.toggle("hidden", !connected || !card || !card.authenticated);

    if (connected && card && card.hasPin && !card.authenticated) {
      $("triesIndicator").textContent = `Còn ${card.pinTries} / 3 lượt`;
      $("lockedAlert").classList.toggle("hidden", !card.pinLocked);
      $("unblockPanel").classList.toggle("hidden", !card.pinLocked);
      $("verifyPinInput").disabled = !!card.pinLocked;
      $("btnDoVerify").disabled = !!card.pinLocked;
    }

    if (connected && card && card.authenticated) {
      if (info) {
        $("dispFullName").textContent = info.fullName;
        $("dispCid").textContent = info.customerId;
        $("dispDob").textContent = info.dob;
        $("dispCccd").textContent = info.idNumber;
        $("dispTierBadge").textContent = "Hạng: " + info.tierName;

        $("inpCid").value = info.customerId;
        $("inpName").value = info.fullName;
        $("inpDob").value = info.dob;
        $("inpCccd").value = info.idNumber;
        $("inpTier").value = String(info.tier);
      } else {
        $("dispFullName").textContent = "(Chưa có thông tin lưu trên thẻ)";
        $("dispCid").textContent = "—";
        $("dispDob").textContent = "—";
        $("dispCccd").textContent = "—";
        $("dispTierBadge").textContent = "Hạng: Thường";
      }
      updateByteCounters();
      renderSubTabs();
    }

    renderRental();
  }

  function renderRental() {
    const { connected, card, rental, fleet } = appState || {};
    const authed = !!(connected && card && card.authenticated);
    $("rentLockedBox").classList.toggle("hidden", authed);
    $("rentMainBox").classList.toggle("hidden", !authed);
    if (!authed) return;

    const renting = !!(rental && rental.renting);
    const tierName = card.tierName || "Thường";
    const discPct = Number(card.discountPercent || 0);

    $("rentTierBadge").textContent = `Hạng: ${tierName} (-${discPct}% chiết khấu)`;
    $("rentStatusTitle").textContent = renting
      ? `Đang thuê xe ${rental.vehicleId}`
      : "Sẵn sàng nhận xe điện";

    setStatus(
      $("rentChipState"),
      renting ? "dot-warn" : "dot-ok",
      renting ? "Đang thuê (0x01)" : "Rảnh (0x00)"
    );
    $("rentVehDisp").textContent = renting ? rental.vehicleId : "—";
    $("rentBatDisp").textContent = renting ? rental.batterySerial : "—";
    $("rentTimeDisp").textContent = renting ? formatTs(rental.checkoutTs) : "—";

    $("rentFleetCard").classList.toggle("hidden", renting);
    $("rentReturnCard").classList.toggle("hidden", !renting);

    // Render station fleet
    const grid = $("fleetGrid");
    const list = fleet || [];
    grid.innerHTML = list.map((v) => `
      <div class="mock-item">
        <div class="mock-head">
          <span class="mock-title">${escapeHtml(v.vehicleId)}</span>
          <span class="status-val"><span class="dot dot-ok"></span>Sẵn sàng</span>
        </div>
        <div class="mock-sub">${escapeHtml(v.model)}</div>
        <div class="muted">Pin gắn kèm: <code>${escapeHtml(v.batterySerial)}</code> (${v.batterySoc}%)</div>
        <button type="button" class="btn btn-primary btn-sm btn-rent-bike"
          data-veh="${escapeHtml(v.vehicleId)}"
          data-bat="${escapeHtml(v.batterySerial)}">Nhận xe này</button>
      </div>
    `).join("");

    // Render receipt if present
    const rcptBox = $("rentReceiptCard");
    if (lastReceipt && !renting) {
      rcptBox.classList.remove("hidden");
      $("rcptVehBat").textContent = `${lastReceipt.vehicleId || "—"} / ${lastReceipt.batterySerial || "—"}`;
      $("rcptDuration").textContent = formatDuration(lastReceipt.durationSec);
      $("rcptBlocks").textContent = `${lastReceipt.blocks} block`;
      $("rcptGross").textContent = formatVnd(lastReceipt.grossFee);
      $("rcptTierInfo").textContent = `${lastReceipt.tierName} -${lastReceipt.discountPercent}%`;
      $("rcptDiscount").textContent = "-" + formatVnd(lastReceipt.discountAmount);
      $("rcptFinal").textContent = formatVnd(lastReceipt.finalFee);
    } else {
      rcptBox.classList.add("hidden");
    }
  }

  function renderSubTabs() {
    document.querySelectorAll("#authSubNav .sub-tab").forEach((b) => {
      b.classList.toggle("active", b.dataset.sub === activeSubTab);
    });
    document.querySelectorAll(".sub-panel").forEach((p) => {
      p.classList.toggle("hidden", p.id !== activeSubTab);
    });
  }

  function updateByteCounters() {
    const fields = [
      ["inpCid", "cntCid", 20],
      ["inpName", "cntName", 64],
      ["inpDob", "cntDob", 12],
      ["inpCccd", "cntCccd", 20]
    ];
    for (const [id, cnt, max] of fields) {
      const len = utf8Bytes($(id).value);
      const el = $(cnt);
      el.textContent = `${len}/${max}B`;
      el.classList.toggle("over", len > max);
    }
  }

  // Events
  $("mainNav").addEventListener("click", (e) => {
    const btn = e.target.closest(".nav-tab");
    if (btn) { activeTab = btn.dataset.tab; render(); }
  });

  $("authSubNav").addEventListener("click", (e) => {
    const btn = e.target.closest(".sub-tab");
    if (btn) { activeSubTab = btn.dataset.sub; renderSubTabs(); }
  });

  $("btnToggleApdu").addEventListener("click", () => {
    apduVisible = !apduVisible;
    $("workspace").classList.toggle("apdu-hidden", !apduVisible);
    loadTraces();
  });

  document.querySelectorAll(".toggle-vis").forEach((btn) => {
    btn.addEventListener("click", () => {
      const ids = btn.dataset.target.split(",");
      const first = $(ids[0]);
      const show = first.type === "password";
      ids.forEach((id) => { $(id).type = show ? "text" : "password"; });
      btn.textContent = show ? "Ẩn PIN" : "Hiện PIN";
    });
  });

  $("modeSelect").addEventListener("change", async (e) => {
    try {
      appState = await api("POST", "/api/card/mode", { mode: e.target.value });
      toast("Đã chuyển sang chế độ " + (e.target.value === "sim" ? "Giả lập jCardSim" : "Đầu đọc PC/SC"), false);
      render();
    } catch (err) { toast(err.message, true); }
  });

  $("btnConnect").addEventListener("click", async () => {
    try {
      appState = await api("POST", "/api/card/connect", { reader: $("readerSelect").value || null });
      toast("Đã cắm thẻ thành công", false);
      render();
    } catch (err) { toast(err.message, true); }
  });

  $("btnDisconnect").addEventListener("click", async () => {
    try {
      appState = await api("POST", "/api/card/disconnect", {});
      $("verifyPinInput").value = "";
      toast("Đã rút thẻ (phiên RAM đã xóa, dữ liệu EEPROM được giữ nguyên)", false);
      render();
    } catch (err) { toast(err.message, true); }
  });

  async function resetBlank() {
    try {
      appState = await api("POST", "/api/card/reset", {});
      activeTab = "tabPinInfo";
      $("verifyPinInput").value = "";
      toast("Đã lắp phôi thẻ trắng mới — mời tạo mã PIN", false);
      render();
    } catch (err) { toast(err.message, true); }
  }
  $("btnResetBlank").addEventListener("click", resetBlank);
  $("btnWelcomeBlank").addEventListener("click", resetBlank);

  async function initSample() {
    try {
      appState = await api("POST", "/api/card/sample", {});
      activeTab = "tabPinInfo";
      activeSubTab = "subPanelInfo";
      toast("Đã nạp thẻ mẫu (PIN: 123456, Chủ thẻ: Phạm Viết Hùng)", false);
      render();
    } catch (err) { toast(err.message, true); }
  }
  $("btnInitSample").addEventListener("click", initSample);
  $("btnWelcomeSample").addEventListener("click", initSample);

  $("formCreatePin").addEventListener("submit", async (e) => {
    e.preventDefault();
    const p1 = $("newCardPin").value.trim();
    const p2 = $("newCardPinConfirm").value.trim();
    if (p1 !== p2) { toast("Hai lần nhập mã PIN không khớp", true); return; }
    try {
      appState = await api("POST", "/api/pin/create", { pin: p1 });
      $("newCardPin").value = "";
      $("newCardPinConfirm").value = "";
      toast("Đã tạo mã PIN thành công — mời đăng nhập thẻ", false);
      render();
    } catch (err) { toast(err.message, true); }
  });

  $("keypad").addEventListener("click", (e) => {
    const b = e.target.closest(".k-btn");
    if (!b) return;
    const inp = $("verifyPinInput");
    if (inp.disabled) return;
    const k = b.dataset.k;
    if (k === "clear") inp.value = "";
    else if (k === "back") inp.value = inp.value.slice(0, -1);
    else if (inp.value.length < 8) inp.value += k;
  });

  async function submitVerifyPin(pinVal) {
    try {
      appState = await api("POST", "/api/pin/verify", { pin: pinVal });
      $("verifyPinInput").value = "";
      activeSubTab = "subPanelInfo";
      toast("Xác thực mã PIN thành công", false);
      render();
    } catch (err) {
      $("verifyPinInput").value = "";
      toast(err.message, true);
      await loadState();
    }
  }
  $("btnDoVerify").addEventListener("click", () => submitVerifyPin($("verifyPinInput").value.trim()));
  $("verifyPinInput").addEventListener("keydown", (e) => {
    if (e.key === "Enter") submitVerifyPin($("verifyPinInput").value.trim());
  });
  $("btnTryWrongPin").addEventListener("click", () => submitVerifyPin("000000"));

  $("formUnblock").addEventListener("submit", async (e) => {
    e.preventDefault();
    try {
      appState = await api("POST", "/api/pin/unblock", {
        puk: $("unblockPuk").value.trim(),
        newPin: $("unblockNewPin").value.trim()
      });
      $("verifyPinInput").value = "";
      toast("Đã mở khóa thẻ — mời đăng nhập bằng PIN mới", false);
      render();
    } catch (err) { toast(err.message, true); }
  });

  $("btnLogout").addEventListener("click", async () => {
    try {
      appState = await api("POST", "/api/pin/logout", {});
      toast("Đã đăng xuất phiên thẻ", false);
      render();
    } catch (err) { toast(err.message, true); }
  });

  $("btnReadFromCard").addEventListener("click", async () => {
    try {
      const info = await api("GET", "/api/info");
      appState.info = info;
      toast("Đã đọc lại thông tin từ EEPROM của thẻ", false);
      render();
    } catch (err) { toast(err.message, true); }
  });

  ["inpCid", "inpName", "inpDob", "inpCccd"].forEach((id) => $(id).addEventListener("input", updateByteCounters));

  $("formSaveInfo").addEventListener("submit", async (e) => {
    e.preventDefault();
    try {
      await api("POST", "/api/info", {
        tier: Number($("inpTier").value),
        customerId: $("inpCid").value.trim(),
        fullName: $("inpName").value.trim(),
        dob: $("inpDob").value.trim(),
        idNumber: $("inpCccd").value.trim()
      });
      toast("Đã ghi thông tin chủ thẻ xuống EEPROM", false);
      await loadState();
    } catch (err) { toast(err.message, true); }
  });

  $("formChangePin").addEventListener("submit", async (e) => {
    e.preventDefault();
    const oldPin = $("chgOldPin").value.trim();
    const newPin = $("chgNewPin").value.trim();
    const cfm = $("chgConfirmPin").value.trim();
    if (newPin !== cfm) { toast("Xác nhận mã PIN mới không khớp", true); return; }
    try {
      appState = await api("POST", "/api/pin/change", { oldPin, newPin });
      $("chgOldPin").value = "";
      $("chgNewPin").value = "";
      $("chgConfirmPin").value = "";
      toast("Đã cập nhật mã PIN mới", false);
      render();
    } catch (err) {
      toast(err.message, true);
      await loadState();
    }
  });

  $("btnClearTraces").addEventListener("click", async () => {
    await api("POST", "/api/traces/clear", {});
    loadTraces();
  });

  // Tab 2: Thuê & Trả xe điện
  $("btnRentGoAuth").addEventListener("click", () => {
    activeTab = "tabPinInfo";
    render();
  });
  $("btnRentQuickSample").addEventListener("click", async () => {
    try {
      lastReceipt = null;
      appState = await api("POST", "/api/card/sample", {});
      toast("Đã nạp thẻ mẫu (PIN: 123456, Hạng Vé tháng -20%) — sẵn sàng thuê xe", false);
      render();
    } catch (err) { toast(err.message, true); }
  });

  $("btnReadRental").addEventListener("click", async () => {
    try {
      const rental = await api("GET", "/api/rental");
      appState.rental = rental;
      if (appState.card) appState.card.renting = !!rental.renting;
      toast("Đã đọc lại trạng thái thuê xe từ EEPROM của chip", false);
      render();
    } catch (err) { toast(err.message, true); }
  });

  $("fleetGrid").addEventListener("click", async (e) => {
    const btn = e.target.closest(".btn-rent-bike");
    if (!btn) return;
    try {
      lastReceipt = null;
      appState = await api("POST", "/api/rental/rent", {
        vehicleId: btn.dataset.veh,
        batterySerial: btn.dataset.bat
      });
      toast(`Đã ghi trạng thái nhận xe ${btn.dataset.veh} (Pin ${btn.dataset.bat}) vào EEPROM`, false);
      render();
    } catch (err) { toast(err.message, true); }
  });

  $("simDurationPills").addEventListener("click", (e) => {
    const btn = e.target.closest(".pill-btn");
    if (!btn) return;
    selectedSimMinutes = Number(btn.dataset.min);
    $("inpCustomMinutes").value = "";
    document.querySelectorAll("#simDurationPills .pill-btn").forEach((b) => b.classList.toggle("active", b === btn));
    $("simPreviewHint").textContent = selectedSimMinutes < 0
      ? "Chế độ: Thời gian thực"
      : `Mô phỏng trả sau +${selectedSimMinutes} phút`;
  });

  $("inpCustomMinutes").addEventListener("input", (e) => {
    const raw = e.target.value.trim();
    if (raw !== "") {
      selectedSimMinutes = Math.max(0, Number(raw));
      document.querySelectorAll("#simDurationPills .pill-btn").forEach((b) => b.classList.remove("active"));
      $("simPreviewHint").textContent = `Mô phỏng trả sau +${selectedSimMinutes} phút`;
    } else {
      selectedSimMinutes = -1;
      const first = document.querySelector('#simDurationPills .pill-btn[data-min="-1"]');
      if (first) first.classList.add("active");
      $("simPreviewHint").textContent = "Chế độ: Thời gian thực";
    }
  });

  $("btnReturnVehicle").addEventListener("click", async () => {
    try {
      const payload = selectedSimMinutes >= 0 ? { simulatedMinutes: selectedSimMinutes } : {};
      const res = await api("POST", "/api/rental/return", payload);
      lastReceipt = res.receipt;
      appState = res.state;
      toast(`Đã trả xe — Chip tính cước: ${formatVnd(lastReceipt.finalFee)} (Giảm ${lastReceipt.discountPercent}%)`, false);
      render();
    } catch (err) { toast(err.message, true); }
  });

  $("btnCloseReceipt").addEventListener("click", () => {
    lastReceipt = null;
    renderRental();
  });

  loadState();
  loadTraces();
})();
