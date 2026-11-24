(() => {
  "use strict";

  const state = {
    sys: null,
    profile: null,
    activeMainTab: "customer",
    activeSubPanel: "panelRent",
    pendingProfAvatarB64: null,
    pendingAdmAvatarB64: null,
    loadedAvatarKey: null,
    avatarVersion: 0
  };

  function clearSessionUi() {
    state.loadedAvatarKey = null;
    state.pendingProfAvatarB64 = null;
    $("receiptBanner").classList.add("hidden");
    $("keyWrapProofBox").classList.add("hidden");
    $("pinInput").value = "";
    $("oldPinInput").value = "";
    $("newPinInput").value = "";
    $("profAvatarFile").value = "";
    $("btnUploadAvatar").disabled = true;
    $("dashAvatar").removeAttribute("src");
  }

  const $ = (id) => document.getElementById(id);

  function fmtVnd(n) {
    return Number(n || 0).toLocaleString("vi-VN") + " đ";
  }

  function fmtTs(sec) {
    if (!sec) return "—";
    return new Date(sec * 1000).toLocaleString("vi-VN");
  }

  function utf8Len(str) {
    return new TextEncoder().encode(str || "").length;
  }

  function showToast(msg, isError) {
    const el = $("toastArea");
    el.textContent = msg;
    el.className = "toast-inline " + (isError ? "toast-err" : "toast-ok");
  }

  function showReceipt(title, detailsHtml, rsaStatus) {
    const banner = $("receiptBanner");
    const isOk = rsaStatus === "VERIFIED";
    banner.className = "receipt-banner" + (isOk ? "" : " warn");
    const badge = rsaStatus
      ? `<span class="pill ${isOk ? "pill-ok" : "pill-warn"}">RSA-1024: ${rsaStatus}</span>`
      : "";
    banner.innerHTML = `<div class="receipt-top"><strong>${title}</strong>${badge}</div><div>${detailsHtml}</div>`;
    banner.classList.remove("hidden");
  }

  async function api(method, path, body) {
    const opts = { method, headers: {} };
    if (body !== undefined) {
      opts.headers["Content-Type"] = "application/json; charset=UTF-8";
      opts.body = JSON.stringify(body);
    }
    const resp = await fetch(path, opts);
    const json = await resp.json();
    refreshTraces();
    if (!json.ok) {
      const swTag = json.sw ? ` [SW=${json.sw}]` : "";
      throw new Error((json.error || "Yêu cầu thất bại") + swTag);
    }
    return json.data;
  }

  // Compress any selected image on HTML5 Canvas to 160x160 JPEG <= 6000 bytes
  function compressImageToJpegBase64(file) {
    return new Promise((resolve, reject) => {
      const reader = new FileReader();
      reader.onerror = () => reject(new Error("Không đọc được file ảnh"));
      reader.onload = () => {
        const img = new Image();
        img.onerror = () => reject(new Error("File ảnh không hợp lệ"));
        img.onload = () => {
          const size = 160;
          const canvas = document.createElement("canvas");
          canvas.width = size;
          canvas.height = size;
          const ctx = canvas.getContext("2d");
          const minSide = Math.min(img.width, img.height);
          const sx = (img.width - minSide) / 2;
          const sy = (img.height - minSide) / 2;
          ctx.drawImage(img, sx, sy, minSide, minSide, 0, 0, size, size);

          let quality = 0.78;
          let dataUrl = canvas.toDataURL("image/jpeg", quality);
          while (quality > 0.25 && Math.ceil((dataUrl.length - 23) * 0.75) > 5800) {
            quality -= 0.1;
            dataUrl = canvas.toDataURL("image/jpeg", quality);
          }
          const approxBytes = Math.ceil((dataUrl.length - dataUrl.indexOf(",") - 1) * 0.75);
          if (approxBytes > 8000) {
            reject(new Error("Ảnh sau khi nén vẫn lớn hơn giới hạn 8 KB của chip"));
            return;
          }
          resolve({ dataUrl, approxBytes });
        };
        img.src = reader.result;
      };
      reader.readAsDataURL(file);
    });
  }

  async function refreshState() {
    try {
      state.sys = await api("GET", "/api/system/state");
      const cs = state.sys.cardStatus;
      if (cs && cs.mkUnlocked && cs.hasProfile) {
        try {
          state.profile = await api("GET", "/api/profile");
        } catch (e) {
          state.profile = null;
        }
      } else {
        state.profile = null;
      }
      renderAll();
      if (cs && cs.userAuthenticated && state.activeSubPanel === "panelLogs") {
        await refreshTxLogs();
      }
    } catch (e) {
      showToast(e.message, true);
    }
  }

  async function refreshTraces() {
    try {
      const resp = await fetch("/api/apdu/traces");
      const json = await resp.json();
      if (!json.ok) return;
      const list = $("traceList");
      const items = json.data || [];
      if (items.length === 0) {
        list.innerHTML = `<div class="muted center" style="padding:20px;">Chưa có gói APDU nào được gửi.</div>`;
        return;
      }
      list.innerHTML = items.map((t) => {
        const ok = t.swHex === "9000";
        const rsaPill = t.rsaStatus
          ? `<span class="pill ${t.rsaStatus === "VERIFIED" ? "pill-ok" : "pill-warn"}">${t.rsaStatus}</span>`
          : "";
        return `
          <div class="trace-item">
            <div class="trace-top">
              <span class="trace-name">${escapeHtml(t.name)}</span>
              <div>
                ${rsaPill}
                <span class="pill ${ok ? "pill-ok" : "pill-danger"}">${t.swHex}</span>
                <span class="muted">${t.durationMs}ms</span>
              </div>
            </div>
            <div class="trace-hex"><strong>C:</strong> ${escapeHtml(t.commandHex)}</div>
            ${t.responseHex ? `<div class="trace-hex"><strong>R:</strong> ${escapeHtml(t.responseHex)}</div>` : ""}
          </div>
        `;
      }).join("");
    } catch (ignored) {}
  }

  function escapeHtml(s) {
    return String(s || "").replace(/[&<>"']/g, (c) => ({
      "&": "&amp;", "<": "&lt;", ">": "&gt;", "\"": "&quot;", "'": "&#39;"
    }[c]));
  }

  function renderAll() {
    const sys = state.sys;
    if (!sys) return;
    const cs = sys.cardStatus;

    // Top bar controls
    $("modeSelect").value = sys.mode;
    const readerSel = $("readerSelect");
    if (sys.mode === "pcsc") {
      readerSel.classList.remove("hidden");
      const readers = sys.readers || [];
      readerSel.innerHTML = readers.length
        ? readers.map((r) => `<option value="${escapeHtml(r)}">${escapeHtml(r)}</option>`).join("")
        : `<option value="">(Không tìm thấy đầu đọc)</option>`;
    } else {
      readerSel.classList.add("hidden");
    }
    $("btnConnect").classList.toggle("hidden", !!sys.connected);
    $("btnDisconnect").classList.toggle("hidden", !sys.connected);

    // Status pills
    const pConn = $("pillConnection");
    pConn.textContent = sys.connected
      ? `Đã kết nối (${sys.mode === "sim" ? "jCardSim" : "PC/SC"})`
      : "Chưa cắm thẻ";
    pConn.className = "pill " + (sys.connected ? "pill-ok" : "pill-muted");

    const pUid = $("pillUid");
    const pAuth = $("pillAuth");
    const pPk = $("pillPk");
    if (cs && cs.isIssued) {
      pUid.textContent = "UID: " + cs.cardUid;
      pUid.className = "pill pill-info";
      pUid.classList.remove("hidden");

      pPk.textContent = cs.publicKeyRegistered ? "RSA Public Key: Đã đăng ký" : "RSA Public Key: Chưa đăng ký";
      pPk.className = "pill " + (cs.publicKeyRegistered ? "pill-ok" : "pill-warn");
      pPk.classList.remove("hidden");

      if (cs.pinLocked) {
        pAuth.textContent = "PIN BỊ KHÓA (0/3)";
        pAuth.className = "pill pill-danger";
      } else if (cs.userAuthenticated) {
        pAuth.textContent = "Khách hàng (MK đã giải bọc)";
        pAuth.className = "pill pill-ok";
      } else if (cs.adminAuthenticated) {
        pAuth.textContent = "Quản trị viên PUK (MK đã giải bọc)";
        pAuth.className = "pill pill-warn";
      } else {
        pAuth.textContent = "Chưa đăng nhập PIN";
        pAuth.className = "pill pill-muted";
      }
    } else {
      pUid.classList.add("hidden");
      pPk.classList.add("hidden");
      pAuth.textContent = sys.connected ? "Phôi thẻ trắng (chưa phát hành)" : "Chưa đăng nhập";
      pAuth.className = "pill pill-muted";
    }

    // Main tab switching
    $("viewCustomer").classList.toggle("hidden", state.activeMainTab !== "customer");
    $("viewAdmin").classList.toggle("hidden", state.activeMainTab !== "admin");
    $("tabCustomer").classList.toggle("active", state.activeMainTab === "customer");
    $("tabAdmin").classList.toggle("active", state.activeMainTab === "admin");

    renderCustomerView();
  }

  function renderCustomerView() {
    const sys = state.sys;
    const cs = sys.cardStatus;
    const connectedIssued = sys.connected && cs && cs.isIssued;
    const userAuthed = connectedIssued && cs.userAuthenticated;

    $("custWelcomeCard").classList.toggle("hidden", connectedIssued);
    $("custPinCard").classList.toggle("hidden", !connectedIssued || userAuthed);
    $("custDashboard").classList.toggle("hidden", !userAuthed);

    if (!connectedIssued) {
      $("welcomeMsg").innerHTML = sys.connected
        ? "Thẻ hiện tại là <strong>phôi thẻ trắng chưa phát hành</strong>. Hãy bấm <strong>Phát hành nhanh thẻ mẫu</strong> hoặc chuyển sang tab <strong>Quản trị viên (Admin)</strong> để khởi tạo thẻ."
        : "Hãy bấm <strong>Phát hành nhanh thẻ mẫu</strong> ở thanh trên cùng để khởi tạo ngay một thẻ mẫu hoàn chỉnh (PIN: <code>123456</code>, PUK: <code>87654321</code>, số dư 200.000 đ), hoặc bấm <strong>Cắm thẻ</strong>.";
      return;
    }

    if (!userAuthed) {
      $("pinTriesBadge").textContent = `Còn ${cs.pinTries} / 3 lần thử`;
      $("pinLockedBanner").classList.toggle("hidden", !cs.pinLocked);
      $("btnVerifyPin").disabled = !!cs.pinLocked;
      $("pinInput").disabled = !!cs.pinLocked;
      return;
    }

    // Authenticated Dashboard Hero
    const prof = state.profile || {};
    $("dashName").textContent = prof.fullName || "(Chưa cập nhật hồ sơ)";
    $("dashCustomerId").textContent = prof.customerId || "—";
    $("dashDob").textContent = prof.dob || "—";
    $("dashIdNumber").textContent = prof.idNumber || "—";
    $("dashUid").textContent = cs.cardUid;

    const tb = $("dashTierBadge");
    tb.textContent = `${cs.tierName} (-${cs.discountPercent}%)`;
    tb.className = "tier-badge" + (cs.tier === 2 ? " tier-vip" : cs.tier === 1 ? " tier-monthly" : "");

    $("dashBalance").textContent = fmtVnd(cs.balance);
    $("dashPoints").textContent = `${cs.ecoPoints} điểm`;
    $("walletEcoDisplay").textContent = `${cs.ecoPoints} điểm`;

    if (cs.avatarPlainLen > 0) {
      const nextKey = `${cs.cardUid}:${cs.avatarPlainLen}:${state.avatarVersion}`;
      if (state.loadedAvatarKey !== nextKey) {
        state.loadedAvatarKey = nextKey;
        $("dashAvatar").src = "/api/avatar?v=" + encodeURIComponent(nextKey);
      }
      $("dashAvatar").classList.remove("hidden");
      $("dashAvatarEmpty").classList.add("hidden");
    } else {
      state.loadedAvatarKey = null;
      $("dashAvatar").classList.add("hidden");
      $("dashAvatarEmpty").classList.remove("hidden");
    }

    const rental = sys.rentalState;
    const isRenting = rental && rental.status === "RENTING";
    $("dashRentalStatus").textContent = isRenting ? `Đang thuê ${rental.vehicleId}` : "Đang rảnh";
    $("dashRentalMeta").textContent = isRenting
      ? `Pin: ${rental.batterySerial} • Từ ${fmtTs(rental.checkoutTs)}`
      : "Sẵn sàng nhận xe điện";

    // Fill profile edit form
    $("profId").value = prof.customerId || "";
    $("profName").value = prof.fullName || "";
    $("profDob").value = prof.dob || "";
    $("profCccd").value = prof.idNumber || "";
    updateProfileByteCounters();

    // Render sub-panels
    renderVehiclesPanel(isRenting, rental);
    renderSwapPanel(isRenting, rental);
    renderReturnPanel(isRenting, rental, cs.discountPercent);
    updateRedeemPreview();
  }

  function renderVehiclesPanel(isRenting, rental) {
    const notice = $("rentActiveNotice");
    notice.classList.toggle("hidden", !isRenting);
    if (isRenting) {
      $("rentActiveVeh").textContent = rental.vehicleId;
      $("rentActiveBat").textContent = rental.batterySerial;
    }
    const vehicles = (state.sys.inventory && state.sys.inventory.vehicles) || [];
    $("vehicleGrid").innerHTML = vehicles.map((v) => {
      const avail = v.status === "AVAILABLE";
      return `
        <div class="veh-card">
          <div class="veh-top">
            <span class="veh-id">${escapeHtml(v.vehicleId)}</span>
            <span class="pill ${avail ? "pill-ok" : "pill-warn"}">${avail ? "Sẵn sàng" : "Đang thuê"}</span>
          </div>
          <div class="veh-model">${escapeHtml(v.model)}</div>
          <div class="veh-meta">Pin gắn sẵn: <code>${escapeHtml(v.batterySerial)}</code> (${v.batterySoc}%)</div>
          <button class="btn btn-primary btn-sm" data-rent-veh="${escapeHtml(v.vehicleId)}"
            ${(!avail || isRenting) ? "disabled" : ""}>Thuê xe này</button>
        </div>
      `;
    }).join("");
  }

  function renderSwapPanel(isRenting, rental) {
    $("swapIdleNotice").classList.toggle("hidden", isRenting);
    $("swapForm").classList.toggle("hidden", !isRenting);
    if (!isRenting) return;
    $("swapOldSerial").value = rental.batterySerial || "";
    const bats = (state.sys.inventory && state.sys.inventory.batteries) || [];
    $("swapNewSerial").innerHTML = bats.map((b) =>
      `<option value="${escapeHtml(b.serial)}">${escapeHtml(b.serial)} — ${escapeHtml(b.slot)} (${b.soc}% ${escapeHtml(b.status)})</option>`
    ).join("");
    updateSocHint();
  }

  function renderReturnPanel(isRenting, rental, discountPct) {
    $("returnIdleNotice").classList.toggle("hidden", isRenting);
    $("returnActiveBox").classList.toggle("hidden", !isRenting);
    if (!isRenting) return;
    $("retVehId").textContent = rental.vehicleId;
    $("retBatSerial").textContent = rental.batterySerial;
    $("retCheckoutTime").textContent = fmtTs(rental.checkoutTs);
    updateReturnFeePreview(discountPct);
  }

  function updateReturnFeePreview(discountPct) {
    const mins = Number($("retSimMinutes").value);
    const durSec = mins >= 0 ? mins * 60 : Math.max(0, Math.floor(Date.now() / 1000) - ((state.sys.rentalState && state.sys.rentalState.checkoutTs) || 0));
    const blocks = durSec === 0 ? 1 : Math.ceil(durSec / 900);
    const gross = blocks * 5000;
    const finalFee = Math.floor(gross * (100 - discountPct) / 100);
    $("retFeePreview").textContent = `${blocks} block × 5.000 đ = ${fmtVnd(gross)} → Giảm ${discountPct}% → Thanh toán: ${fmtVnd(finalFee)}`;
  }

  function updateSocHint() {
    const soc = Number($("swapSocRange").value);
    $("swapSocVal").textContent = soc + "%";
    const hint = $("swapEcoHint");
    if (soc >= 15) {
      hint.textContent = "Đạt ≥ 15% → Cộng +10 Eco-Points";
      hint.className = "badge-eco-ok";
    } else {
      hint.textContent = "Dưới 15% → +0 điểm (pin quá cạn)";
      hint.className = "badge-eco-no";
    }
  }

  function updateRedeemPreview() {
    const pts = Math.max(0, Number($("redeemPointsInput").value || 0));
    $("redeemPreview").textContent = `${pts} điểm → +${fmtVnd(pts * 1000)}`;
  }

  function updateProfileByteCounters() {
    const pairs = [
      ["profId", "cntProfId", 20],
      ["profName", "cntProfName", 64],
      ["profDob", "cntProfDob", 12],
      ["profCccd", "cntProfCccd", 20]
    ];
    for (const [inpId, cntId, max] of pairs) {
      const len = utf8Len($(inpId).value);
      const el = $(cntId);
      el.textContent = `${len}/${max}B`;
      el.classList.toggle("over", len > max);
    }
  }

  async function refreshTxLogs() {
    try {
      const logs = await api("GET", "/api/wallet/logs");
      const tbody = $("txLogBody");
      if (!logs || logs.length === 0) {
        tbody.innerHTML = `<tr><td colspan="5" class="muted center">Chưa có giao dịch nào lưu trên EEPROM.</td></tr>`;
        return;
      }
      tbody.innerHTML = logs.map((row, idx) => `
        <tr>
          <td>#${idx + 1}</td>
          <td><strong>${escapeHtml(row.typeName)}</strong></td>
          <td>${fmtVnd(row.amount)}</td>
          <td><strong>${fmtVnd(row.balanceAfter)}</strong></td>
          <td>${fmtTs(row.timestamp)}</td>
        </tr>
      `).join("");
    } catch (e) {
      showToast(e.message, true);
    }
  }

  function renderKeyWrapProof(data) {
    const box = $("keyWrapProofBox");
    const tbody = $("keyWrapProofBody");
    const b = data.before;
    const a = data.after;
    tbody.innerHTML = `
      <tr>
        <td>Wrapped_MK_PIN (16B)</td>
        <td>${escapeHtml(b.wrappedMkByPin)}</td>
        <td>${escapeHtml(a.wrappedMkByPin)}</td>
        <td><span class="pill ${data.wrappedMkChanged ? "pill-ok" : "pill-danger"}">${data.wrappedMkChanged ? "ĐÃ ĐỔI" : "KHÔNG ĐỔI"}</span></td>
      </tr>
      <tr>
        <td>Profile Cipher (IV+Prefix)</td>
        <td>${escapeHtml(b.profileIv.slice(0, 12))}… / ${escapeHtml(b.profileCipherPrefix.slice(0, 12))}…</td>
        <td>${escapeHtml(a.profileIv.slice(0, 12))}… / ${escapeHtml(a.profileCipherPrefix.slice(0, 12))}…</td>
        <td><span class="pill ${data.profileCipherUnchanged ? "pill-ok" : "pill-danger"}">${data.profileCipherUnchanged ? "GIỮ NGUYÊN 100%" : "ĐÃ ĐỔI"}</span></td>
      </tr>
      <tr>
        <td>Avatar Cipher (IV+Prefix)</td>
        <td>${escapeHtml(b.avatarIv.slice(0, 12))}… / ${escapeHtml(b.avatarCipherPrefix.slice(0, 12))}…</td>
        <td>${escapeHtml(a.avatarIv.slice(0, 12))}… / ${escapeHtml(a.avatarCipherPrefix.slice(0, 12))}…</td>
        <td><span class="pill ${data.avatarCipherUnchanged ? "pill-ok" : "pill-danger"}">${data.avatarCipherUnchanged ? "GIỮ NGUYÊN 100%" : "ĐÃ ĐỔI"}</span></td>
      </tr>
    `;
    box.classList.remove("hidden");
  }

  function switchSubPanel(panelId) {
    state.activeSubPanel = panelId;
    document.querySelectorAll("#custSubTabs .sub-tab").forEach((btn) => {
      btn.classList.toggle("active", btn.dataset.panel === panelId);
    });
    document.querySelectorAll(".action-panel").forEach((p) => {
      p.classList.toggle("hidden", p.id !== panelId);
    });
    if (panelId === "panelLogs") {
      refreshTxLogs();
    }
  }

  // ==================== EVENT BINDINGS ====================
  $("modeSelect").addEventListener("change", async (e) => {
    try {
      await api("POST", "/api/card/mode", { mode: e.target.value });
      showToast("Đã chuyển chế độ sang " + (e.target.value === "sim" ? "Giả lập jCardSim" : "Thẻ thật PC/SC"), false);
      await refreshState();
    } catch (err) { showToast(err.message, true); }
  });

  async function doConnect() {
    try {
      const reader = $("readerSelect").value || null;
      await api("POST", "/api/card/connect", { reader });
      showToast("Đã cắm thẻ thành công!", false);
      await refreshState();
    } catch (err) { showToast(err.message, true); }
  }
  $("btnConnect").addEventListener("click", doConnect);
  $("btnWelcomeConnect").addEventListener("click", doConnect);

  $("btnDisconnect").addEventListener("click", async () => {
    try {
      await api("POST", "/api/card/disconnect", {});
      clearSessionUi();
      showToast("Đã rút thẻ — RAM tạm (Master Key) đã được xóa sạch!", false);
      await refreshState();
    } catch (err) { showToast(err.message, true); }
  });

  async function doQuickSample() {
    try {
      clearSessionUi();
      const tier = Number($("sampleTierSelect").value);
      const res = await api("POST", "/api/card/quick-sample", { tier });
      state.avatarVersion++;
      state.activeMainTab = "customer";
      showToast("Đã phát hành nhanh thẻ mẫu & nạp 200.000 đ (PIN: 123456, PUK: 87654321)", false);
      showReceipt(
        "Phát hành nhanh thẻ mẫu hoàn tất!",
        `UID: <code>${escapeHtml(res.cardUid)}</code> • Hạng: <strong>${escapeHtml(res.tierName)}</strong> • Số dư ban đầu: <strong>${fmtVnd(res.initialBalance)}</strong> • PIN: <code>123456</code> • PUK: <code>87654321</code>`,
        res.verificationStatus
      );
      await refreshState();
    } catch (err) { showToast(err.message, true); }
  }
  $("btnQuickSample").addEventListener("click", doQuickSample);
  $("btnWelcomeSample").addEventListener("click", doQuickSample);

  $("tabCustomer").addEventListener("click", () => { state.activeMainTab = "customer"; renderAll(); });
  $("tabAdmin").addEventListener("click", () => { state.activeMainTab = "admin"; renderAll(); });
  $("btnWelcomeAdmin").addEventListener("click", () => { state.activeMainTab = "admin"; renderAll(); });
  $("btnGotoAdminUnlock").addEventListener("click", () => { state.activeMainTab = "admin"; renderAll(); });
  $("btnToggleInspector").addEventListener("click", () => {
    $("appLayout").classList.toggle("inspector-hidden");
  });
  $("btnClearTraces").addEventListener("click", async () => {
    await api("POST", "/api/apdu/clear", {});
    refreshTraces();
  });

  // PIN keypad & login
  $("pinKeypad").addEventListener("click", (e) => {
    const btn = e.target.closest(".key-btn");
    if (!btn) return;
    const inp = $("pinInput");
    if (inp.disabled) return;
    const k = btn.dataset.key;
    if (k === "clear") inp.value = "";
    else if (k === "back") inp.value = inp.value.slice(0, -1);
    else if (inp.value.length < 8) inp.value += k;
  });

  async function doVerifyPin() {
    try {
      const pin = $("pinInput").value.trim();
      await api("POST", "/api/auth/verify-pin", { pin });
      $("pinInput").value = "";
      showToast("Đăng nhập thành công — Master Key đã được giải bọc vào RAM tạm!", false);
      await refreshState();
    } catch (err) {
      showToast(err.message, true);
      await refreshState();
    }
  }
  $("btnVerifyPin").addEventListener("click", doVerifyPin);
  $("pinInput").addEventListener("keydown", (e) => { if (e.key === "Enter") doVerifyPin(); });
  $("btnDemoWrongPin").addEventListener("click", async () => {
    $("pinInput").value = "000000";
    await doVerifyPin();
  });

  $("btnCustomerLogout").addEventListener("click", async () => {
    try {
      await api("POST", "/api/auth/logout", {});
      clearSessionUi();
      showToast("Đã đăng xuất & xóa trắng Master Key khỏi RAM tạm", false);
      await refreshState();
    } catch (err) { showToast(err.message, true); }
  });

  // Customer sub-tabs
  $("custSubTabs").addEventListener("click", (e) => {
    const btn = e.target.closest(".sub-tab");
    if (btn) switchSubPanel(btn.dataset.panel);
  });

  // Rent Vehicle
  $("vehicleGrid").addEventListener("click", async (e) => {
    const btn = e.target.closest("[data-rent-veh]");
    if (!btn) return;
    try {
      const vehicleId = btn.dataset.rentVeh;
      const res = await api("POST", "/api/mobility/rent", { vehicleId });
      showToast(`Đã thuê xe ${res.vehicleId} thành công!`, false);
      showReceipt(
        `Biên lai Nhận xe điện (#${res.txSeq})`,
        `Mã xe: <strong>${escapeHtml(res.vehicleId)}</strong> • Mã seri pin trên chip: <code>${escapeHtml(res.batterySerial)}</code> • Nhận lúc: ${fmtTs(res.checkoutTs)}`,
        res.verificationStatus
      );
      await refreshState();
    } catch (err) { showToast(err.message, true); }
  });

  $("btnResetFleet").addEventListener("click", async () => {
    try {
      await api("POST", "/api/station/reset-inventory", {});
      showToast("Đã khôi phục đội xe và tủ pin mẫu tại trạm", false);
      await refreshState();
    } catch (err) { showToast(err.message, true); }
  });

  // Swap Battery
  $("swapSocRange").addEventListener("input", updateSocHint);
  $("btnFakeBatSerial").addEventListener("click", () => {
    $("swapOldSerial").value = "BAT-FAKE-9999";
    showToast("Đã điền mã seri pin giả BAT-FAKE-9999 — bấm Đổi pin để xem chip chặn lỗi SW=6A91!", false);
  });
  $("swapForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    try {
      const res = await api("POST", "/api/mobility/swap-battery", {
        returnedSerial: $("swapOldSerial").value.trim(),
        returnedSoc: Number($("swapSocRange").value),
        newSerial: $("swapNewSerial").value
      });
      showToast(`Đổi pin thành công! +${res.pointsAwarded} Eco-Points`, false);
      showReceipt(
        `Biên lai Đổi pin nhanh (#${res.txSeq})`,
        `Pin trả: <code>${escapeHtml(res.returnedSerial)}</code> (${res.returnedSoc}%) &rarr; Pin mới: <code>${escapeHtml(res.newSerial)}</code> • Thưởng: <strong>+${res.pointsAwarded} Eco-Points</strong> (Tổng: ${res.totalEcoPoints} điểm)`,
        res.verificationStatus
      );
      await refreshState();
    } catch (err) { showToast(err.message, true); }
  });

  // Return Vehicle
  $("retSimMinutes").addEventListener("change", () => {
    const disc = (state.sys && state.sys.cardStatus && state.sys.cardStatus.discountPercent) || 0;
    updateReturnFeePreview(disc);
  });
  $("btnDoReturn").addEventListener("click", async () => {
    try {
      const simulatedMinutes = Number($("retSimMinutes").value);
      const simulateAbort = $("retSimulateAbort").checked;
      const res = await api("POST", "/api/mobility/return", { simulatedMinutes, simulateAbort });
      $("retSimulateAbort").checked = false;
      showToast(`Trả xe thành công! Đã thanh toán ${fmtVnd(res.finalFee)}`, false);
      showReceipt(
        `Biên lai Trả xe & Thanh toán (#${res.txSeq})`,
        `Xe: <strong>${escapeHtml(res.vehicleId)}</strong> • Thời lượng: ${Math.round(res.durationSec / 60)} phút • Cước gốc: ${fmtVnd(res.grossFee)} • Chiết khấu: -${fmtVnd(res.discountVnd)} • <strong>Thực trả: ${fmtVnd(res.finalFee)}</strong> • Số dư mới: <strong>${fmtVnd(res.newBalance)}</strong>`,
        res.verificationStatus
      );
      await refreshState();
    } catch (err) {
      showToast(err.message, true);
      await refreshState();
    }
  });

  // Wallet Top-Up & Redeem
  document.querySelectorAll("[data-topup]").forEach((btn) => {
    btn.addEventListener("click", () => { $("topupAmount").value = btn.dataset.topup; });
  });
  $("btnDoTopup").addEventListener("click", async () => {
    try {
      const amount = Number($("topupAmount").value);
      const simulateAbort = $("topupSimulateAbort").checked;
      const res = await api("POST", "/api/wallet/topup", { amount, simulateAbort });
      $("topupSimulateAbort").checked = false;
      showToast(`Nạp thành công ${fmtVnd(res.amount)}!`, false);
      showReceipt(
        `Biên lai Nạp tiền ví (#${res.txSeq})`,
        `Số tiền nạp: <strong>+${fmtVnd(res.amount)}</strong> • Số dư mới trên chip: <strong>${fmtVnd(res.newBalance)}</strong>`,
        res.verificationStatus
      );
      await refreshState();
    } catch (err) {
      showToast(err.message, true);
      await refreshState();
    }
  });

  $("redeemPointsInput").addEventListener("input", updateRedeemPreview);
  $("btnRedeemMax").addEventListener("click", () => {
    const pts = (state.sys && state.sys.cardStatus && state.sys.cardStatus.ecoPoints) || 0;
    $("redeemPointsInput").value = Math.max(1, pts);
    updateRedeemPreview();
  });
  $("btnDoRedeem").addEventListener("click", async () => {
    try {
      const points = Number($("redeemPointsInput").value);
      const res = await api("POST", "/api/wallet/redeem", { points });
      showToast(`Đã đổi ${res.pointsRedeemed} Eco-Points thành ${fmtVnd(res.vndAdded)}!`, false);
      showReceipt(
        `Biên lai Quy đổi Eco-Points (#${res.txSeq})`,
        `Đã đổi: <strong>${res.pointsRedeemed} điểm</strong> &rarr; <strong>+${fmtVnd(res.vndAdded)}</strong> • Số dư mới: <strong>${fmtVnd(res.newBalance)}</strong> • Còn lại: ${res.remainingPoints} điểm`,
        res.verificationStatus
      );
      await refreshState();
    } catch (err) { showToast(err.message, true); }
  });

  $("btnRefreshLogs").addEventListener("click", refreshTxLogs);

  // Profile, Avatar & Change PIN
  ["profId", "profName", "profDob", "profCccd"].forEach((id) => {
    $(id).addEventListener("input", updateProfileByteCounters);
  });

  $("profileForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    try {
      await api("POST", "/api/profile", {
        customerId: $("profId").value.trim(),
        fullName: $("profName").value.trim(),
        dob: $("profDob").value.trim(),
        idNumber: $("profCccd").value.trim()
      });
      showToast("Đã mã hóa AES-128 và cập nhật hồ sơ cá nhân lên chip!", false);
      await refreshState();
    } catch (err) { showToast(err.message, true); }
  });

  $("profAvatarFile").addEventListener("change", async (e) => {
    const file = e.target.files[0];
    if (!file) return;
    try {
      const { dataUrl, approxBytes } = await compressImageToJpegBase64(file);
      state.pendingProfAvatarB64 = dataUrl;
      $("profAvatarMeta").textContent = `Đã nén thành JPEG 160×160 (~${approxBytes} byte, ${Math.ceil(approxBytes / 192)} mảnh APDU). Bấm "Ghi ảnh mới xuống chip".`;
      $("btnUploadAvatar").disabled = false;
    } catch (err) {
      state.pendingProfAvatarB64 = null;
      $("btnUploadAvatar").disabled = true;
      showToast(err.message, true);
    }
  });

  $("btnUploadAvatar").addEventListener("click", async () => {
    if (!state.pendingProfAvatarB64) return;
    try {
      const res = await api("POST", "/api/avatar", { avatarBase64: state.pendingProfAvatarB64 });
      state.pendingProfAvatarB64 = null;
      state.avatarVersion++;
      state.loadedAvatarKey = null;
      $("profAvatarFile").value = "";
      $("btnUploadAvatar").disabled = true;
      showToast(`Đã mã hóa AES-128-CBC & nạp ${res.bytesUploaded} byte ảnh chân dung xuống chip!`, false);
      await refreshState();
    } catch (err) { showToast(err.message, true); }
  });

  $("changePinForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    try {
      const res = await api("POST", "/api/auth/change-pin", {
        oldPin: $("oldPinInput").value.trim(),
        newPin: $("newPinInput").value.trim()
      });
      $("oldPinInput").value = "";
      $("newPinInput").value = "";
      renderKeyWrapProof(res);
      showToast("Đổi mã PIN tức thì thành công — chỉ bọc lại 16B Master Key, hồ sơ & ảnh giữ nguyên 100%!", false);
      await refreshState();
    } catch (err) {
      showToast(err.message, true);
      await refreshState();
    }
  });

  // Admin: Issue, Unblock PUK, Change Tier
  $("admAvatarFile").addEventListener("change", async (e) => {
    const file = e.target.files[0];
    if (!file) { state.pendingAdmAvatarB64 = null; return; }
    try {
      const { dataUrl, approxBytes } = await compressImageToJpegBase64(file);
      state.pendingAdmAvatarB64 = dataUrl;
      $("admAvatarMeta").textContent = `Đã nén JPEG 160×160 (~${approxBytes} byte) sẵn sàng nạp xuống thẻ.`;
    } catch (err) {
      state.pendingAdmAvatarB64 = null;
      showToast(err.message, true);
    }
  });

  $("adminIssueForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    try {
      const res = await api("POST", "/api/admin/issue", {
        resetSimulator: $("admResetSim").checked,
        pin: $("admPin").value.trim(),
        puk: $("admPuk").value.trim(),
        tier: Number($("admTier").value),
        customerId: $("admCid").value.trim(),
        fullName: $("admName").value.trim(),
        dob: $("admDob").value.trim(),
        idNumber: $("admCccd").value.trim(),
        avatarBase64: state.pendingAdmAvatarB64,
        useDefaultAvatar: !state.pendingAdmAvatarB64
      });
      state.pendingAdmAvatarB64 = null;
      clearSessionUi();
      state.avatarVersion++;
      $("admAvatarFile").value = "";
      showToast(`Phát hành thẻ thành công! UID=${res.cardUid} (RSA-${res.rsaModulusBits}). Chuyển sang Kiosk để đăng nhập PIN.`, false);
      await refreshState();
    } catch (err) { showToast(err.message, true); }
  });

  $("adminUnblockForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    try {
      await api("POST", "/api/auth/unblock-puk", {
        puk: $("unblockPukInput").value.trim(),
        newPin: $("unblockNewPinInput").value.trim()
      });
      clearSessionUi();
      showToast("Đã mở khóa PIN thành công bằng PUK! Hồ sơ & ảnh mã hóa được giữ nguyên 100%. Hãy đăng nhập bằng PIN mới.", false);
      state.activeMainTab = "customer";
      await refreshState();
    } catch (err) {
      showToast(err.message, true);
      await refreshState();
    }
  });

  $("btnVerifyPuk").addEventListener("click", async () => {
    try {
      await api("POST", "/api/auth/verify-puk", { puk: $("tierPukInput").value.trim() });
      showToast("Xác thực phiên Quản trị PUK thành công!", false);
      await refreshState();
    } catch (err) {
      showToast(err.message, true);
      await refreshState();
    }
  });

  $("btnAdminSetTier").addEventListener("click", async () => {
    try {
      await api("POST", "/api/admin/tier", { tier: Number($("adminSetTierSelect").value) });
      showToast("Đã cập nhật phân hạng thẻ trên chip!", false);
      await refreshState();
    } catch (err) { showToast(err.message, true); }
  });

  // Boot
  refreshState();
  refreshTraces();
})();
