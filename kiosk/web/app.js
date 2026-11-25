(() => {
  "use strict";

  const $ = (id) => document.getElementById(id);
  let appState = null;
  let activeTab = "tabPinInfo";

  function utf8Bytes(s) {
    return new TextEncoder().encode(s || "").length;
  }

  function escapeHtml(s) {
    return String(s || "").replace(/[&<>"']/g, (c) => ({
      "&": "&amp;", "<": "&lt;", ">": "&gt;", "\"": "&quot;", "'": "&#39;"
    }[c]));
  }

  function toast(msg, isErr) {
    const el = $("toastMsg");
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
      const box = $("traceList");
      if (!list.length) {
        box.innerHTML = `<div class="muted" style="text-align:center;padding:18px;">Chưa có lệnh APDU nào.</div>`;
        return;
      }
      box.innerHTML = list.map((t) => `
        <div class="trace-row">
          <div class="trace-top">
            <strong>${escapeHtml(t.name)}</strong>
            <span>
              <span class="pill ${t.sw === "9000" ? "pill-ok" : "pill-danger"}">${t.sw}</span>
              <span class="muted">${t.ms}ms</span>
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

    // Status pills
    $("stConn").textContent = connected ? `Đã cắm thẻ (${mode === "sim" ? "jCardSim" : "PC/SC"})` : "Chưa cắm thẻ";
    $("stConn").className = "pill " + (connected ? "pill-ok" : "pill-muted");

    if (!connected || !card) {
      $("stPin").textContent = "PIN: —";
      $("stPin").className = "pill pill-muted";
      $("stAuth").textContent = "Phiên: Chưa kết nối";
      $("stAuth").className = "pill pill-muted";
      $("stInfo").textContent = "EEPROM: —";
      $("stInfo").className = "pill pill-muted";
    } else {
      $("stPin").textContent = !card.hasPin
        ? "PIN: Chưa khởi tạo"
        : card.pinLocked ? "PIN: ĐÃ KHÓA (0/3)" : `PIN: Còn ${card.pinTries}/3 lần`;
      $("stPin").className = "pill " + (!card.hasPin ? "pill-warn" : card.pinLocked ? "pill-danger" : "pill-ok");

      $("stAuth").textContent = card.authenticated ? "Phiên: Đã xác thực PIN" : "Phiên: Chưa đăng nhập";
      $("stAuth").className = "pill " + (card.authenticated ? "pill-ok" : "pill-muted");

      $("stInfo").textContent = card.hasInfo ? `EEPROM: Đã lưu (${card.tierName})` : "EEPROM: Chưa có hồ sơ";
      $("stInfo").className = "pill " + (card.hasInfo ? "pill-ok" : "pill-muted");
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
      $("triesIndicator").textContent = `Còn ${card.pinTries} / 3 lần thử`;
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
    }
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
      toast("Đã cắm thẻ thành công!", false);
      render();
    } catch (err) { toast(err.message, true); }
  });

  $("btnDisconnect").addEventListener("click", async () => {
    try {
      appState = await api("POST", "/api/card/disconnect", {});
      $("verifyPinInput").value = "";
      toast("Đã rút thẻ khỏi đầu đọc (phiên RAM đã xóa, dữ liệu EEPROM giữ nguyên)", false);
      render();
    } catch (err) { toast(err.message, true); }
  });

  async function resetBlank() {
    try {
      appState = await api("POST", "/api/card/reset", {});
      activeTab = "tabPinInfo";
      $("verifyPinInput").value = "";
      toast("Đã lắp phôi thẻ trắng mới — mời tạo mã PIN!", false);
      render();
    } catch (err) { toast(err.message, true); }
  }
  $("btnResetBlank").addEventListener("click", resetBlank);
  $("btnWelcomeBlank").addEventListener("click", resetBlank);

  async function initSample() {
    try {
      appState = await api("POST", "/api/card/sample", {});
      activeTab = "tabPinInfo";
      toast("Đã nạp nhanh thẻ mẫu (PIN: 123456, Chủ thẻ: Phạm Viết Hùng)", false);
      render();
    } catch (err) { toast(err.message, true); }
  }
  $("btnInitSample").addEventListener("click", initSample);
  $("btnWelcomeSample").addEventListener("click", initSample);

  $("formCreatePin").addEventListener("submit", async (e) => {
    e.preventDefault();
    const p1 = $("newCardPin").value.trim();
    const p2 = $("newCardPinConfirm").value.trim();
    if (p1 !== p2) { toast("Hai lần nhập mã PIN không khớp!", true); return; }
    try {
      appState = await api("POST", "/api/pin/create", { pin: p1 });
      $("newCardPin").value = "";
      $("newCardPinConfirm").value = "";
      toast("Đã tạo mã PIN trên thẻ thành công! Mời nhập PIN để đăng nhập.", false);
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
      toast("Xác thực mã PIN thành công!", false);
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
      toast("Đã mở khóa thẻ thành công! Bộ đếm khôi phục 3/3, mời đăng nhập bằng PIN mới.", false);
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
      toast("Đã đọc trực tiếp thông tin từ EEPROM của thẻ (GET_INFO)!", false);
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
      toast("Đã lưu thông tin chủ thẻ xuống EEPROM thành công (SET_INFO)!", false);
      await loadState();
    } catch (err) { toast(err.message, true); }
  });

  $("formChangePin").addEventListener("submit", async (e) => {
    e.preventDefault();
    const oldPin = $("chgOldPin").value.trim();
    const newPin = $("chgNewPin").value.trim();
    const cfm = $("chgConfirmPin").value.trim();
    if (newPin !== cfm) { toast("Xác nhận mã PIN mới không khớp!", true); return; }
    try {
      appState = await api("POST", "/api/pin/change", { oldPin, newPin });
      $("chgOldPin").value = "";
      $("chgNewPin").value = "";
      $("chgConfirmPin").value = "";
      toast("Đã thay đổi mã PIN thành công (CHANGE_PIN)!", false);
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

  loadState();
  loadTraces();
})();
