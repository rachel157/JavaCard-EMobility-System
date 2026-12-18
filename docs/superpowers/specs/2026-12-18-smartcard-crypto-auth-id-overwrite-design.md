# Thiết kế: Mật mã trên Chip (AES Master Key + KDF PIN/PUK), Xác thực RSA Challenge-Response, Mã thẻ Có cấu trúc & Ghi đè Thẻ

**Ngày:** 2026-12-18  
**Trạng thái:** Chờ duyệt

---

## 1. Mục tiêu
Hoàn thiện toàn bộ các yêu cầu kỹ thuật bắt buộc cho báo cáo cuối kỳ môn **Thẻ thông minh** trên hệ thống Xanh-SM (JavaCard 3.0.4 Classic + Spring Boot 3 + PostgreSQL + Next.js 15):
1. **Mã hóa dữ liệu nhạy cảm trên chip (Thông tin cá nhân + Ảnh đại diện)** bằng **AES-128 Master Key** tự sinh trên thẻ; Master Key **không bao giờ lưu bản rõ** trong EEPROM mà được **bọc (wrap)** bằng khóa bảo vệ dẫn xuất từ mã PIN qua hàm dẫn xuất khóa (`KDF(PIN)`), kèm một bản bọc dự phòng bằng `KDF(PUK)` để **khi quên mã PIN vẫn giải mã được dữ liệu và cấp lại PIN mới**.
2. **Sinh cặp khóa bất đối xứng RSA-1024 ngay trên chip** khi phát hành/ghi đè thẻ, lưu `public_key` cùng `card_uid` trong CSDL PostgreSQL, và thực hiện **xác thực Challenge–Response (chữ ký số RSA-SHA256)** trước các thao tác quan trọng của thẻ.
3. **Định dạng ID thẻ có cấu trúc (không ngẫu nhiên):** `Đơn vị (trạm) + Ngày (YYMMDD) + Số thứ tự` (16 byte ASCII, ví dụ `ST01-261218-0001`).
4. **Ghi đè thông tin thẻ cũ/mới (Overwrite / Re-issue):** Cho phép nhân viên quầy ghi đè thông tin chủ thẻ mới lên thẻ đã phát hành (sinh lại khóa RSA, Master Key mới, ID mới, thu hồi bản ghi cũ trong DB — chặn ghi đè nếu thẻ đang thuê xe).

---

## 2. Thiết kế Mật mã trên JavaCard Applet (`EMobilityApplet.java`)

### 2.1. Định danh thẻ (`CARD_UID_LEN = 16`)
- Tăng `CARD_UID_LEN` từ `8` byte lên **`16` byte** ASCII cố định, theo chuẩn:
  - `<UNIT:4>-<YYMMDD:6>-<SEQ:4>` (tổng đúng 16 byte), ví dụ: `ST01-261218-0001` (Trạm `ST-HN-01` → `ST01`, ngày `18/12/2026` → `261218`, số thứ tự `0001` trong ngày tại trạm đó).
- `INS_GET_STATUS (0x01)` trả về **24 byte** (8 byte trạng thái đầu giữ nguyên cấu trúc + 16 byte `cardUid`).

### 2.2. Mã hóa AES-128 Master Key & Bọc bằng KDF(PIN) / KDF(PUK)
- **Tạo Master Key (`16 byte`):** Khi `ISSUE_CARD` (hoặc ghi đè), chip gọi `RandomData.ALG_SECURE_RANDOM` sinh `16 byte` ngẫu nhiên trong **RAM tạm (`CLEAR_ON_DESELECT`)** `activeMasterKey[16]`.
- **Hàm dẫn xuất khóa (KDF trên chip):** Dùng `MessageDigest.ALG_SHA_256` băm lặp (**iterated SHA-256**, 32 vòng) kèm `salt` ngẫu nhiên 8 byte:
  - `KEK_PIN = KDF(PIN, pinSalt)[0..15]` (16 byte → khóa AES-128)
  - `KEK_PUK = KDF(PUK, pukSalt)[0..15]` (16 byte → khóa AES-128)
- **Bọc Master Key (AES-128 ECB NOPAD, 16B → 16B):**
  - `wrappedKeyByPuk[16] = AES_ENC(KEK_PUK, masterKey)` → lưu bền vững trong EEPROM ngay khi phát hành thẻ.
  - `wrappedKeyByPin[16] = AES_ENC(KEK_PIN, masterKey)` → lưu bền vững trong EEPROM khi khách đặt PIN (`CREATE_PIN`) hoặc đổi PIN (`CHANGE_PIN`).
  - **Không bao giờ lưu `masterKey` bản rõ trong EEPROM.**
- **Mã hóa dữ liệu trong EEPROM (AES-128 CBC NOPAD + PKCS#7 padding thủ công):**
  - `infoBuf` (tối đa 128B plaintext → 16B IV + tối đa 144B ciphertext = 160B EEPROM): mã hóa khi `ISSUE_CARD` / `SET_INFO`, giải mã khi `GET_INFO`.
  - `avatarBuf` (tối đa 8192B plaintext → 16B IV + tối đa 8208B ciphertext): mã hóa khi kết thúc `SET_AVATAR` (chunk cuối), giải mã vào RAM/buffer khi bắt đầu `GET_AVATAR`.
- **Luồng vòng đời giải quyết trọn vẹn câu hỏi “Quên PIN có mất dữ liệu không?”:**
  1. **`ISSUE_CARD`:** Sinh `masterKey` trong RAM → sinh `pukSalt` → bọc thành `wrappedKeyByPuk` lưu EEPROM → mã hóa `infoBuf` bằng `masterKey` → giữ `activeMasterKey` trong RAM của phiên cấp thẻ để cho phép `SET_AVATAR` ngay sau đó (bị xóa sạch khi `LOGOUT` / deselect).
  2. **`CREATE_PIN(pin, puk)`** *(tạo PIN lần đầu hoặc sau khi Admin mở khóa PUK)*: Chip kiểm tra `puk` → dẫn xuất `KEK_PUK` → giải bọc `wrappedKeyByPuk` lấy lại `masterKey` vào RAM → sinh `pinSalt` mới → bọc thành `wrappedKeyByPin` lưu EEPROM → cập nhật `userPin` → xóa `masterKey` khỏi RAM.
  3. **`VERIFY_PIN(pin)`:** Chip kiểm tra `userPin` → dẫn xuất `KEK_PIN` → giải bọc `wrappedKeyByPin` nạp `activeMasterKey` vào RAM (`CLEAR_ON_DESELECT`). Từ đây `GET_INFO`, `SET_INFO`, `GET_AVATAR`, `SET_AVATAR` đều dùng `activeMasterKey` để giải mã/mã hóa.
  4. **`CHANGE_PIN(oldPin, newPin)`:** Kiểm tra `oldPin` → giải bọc bằng `KDF(oldPin)` → sinh `pinSalt` mới → bọc lại `wrappedKeyByPin` bằng `KDF(newPin)` → cập nhật `userPin` (dữ liệu đã mã hóa bằng `masterKey` giữ nguyên 100%, không mất dữ liệu).
  5. **`UNBLOCK_PIN(puk)`:** Kiểm tra `puk` → reset `userPin` tries & đặt `hasPin = false`, xóa trắng `wrappedKeyByPin`. Khi khách sang Kiosk tạo PIN mới (`CREATE_PIN`), Backend truyền kèm `puk` từ DB (hoặc nhân viên nhập), chip dùng `wrappedKeyByPuk` khôi phục `masterKey` và bọc lại bằng `KDF(PIN mới)` → **toàn bộ thông tin & ảnh cũ vẫn giải mã được bình thường!**

### 2.3. Cặp khóa RSA-1024 & Xác thực Challenge–Response
- Trên `EMobilityApplet`:
  - Khởi tạo `KeyPair(KeyPair.ALG_RSA, KeyBuilder.LENGTH_RSA_1024)` và `Signature.getInstance(Signature.ALG_RSA_SHA_256_PKCS1, false)`.
  - Khi `ISSUE_CARD` (hoặc ghi đè), chip gọi `rsaKeyPair.genKeyPair()`. `PrivateKey` không bao giờ rời khỏi chip.
  - **`INS_GET_PUBLIC_KEY (0x04)`:** Trả về Public Key của thẻ dạng `[2B modLen][modulus (128B)][2B expLen][exponent (3B)]` (tổng 135 byte).
  - **`INS_SIGN_CHALLENGE (0x05)`:** Nhận `challenge` (16–32 byte ngẫu nhiên từ Server), ký bằng `rsaPrivateKey` với `ALG_RSA_SHA_256_PKCS1`, trả về chữ ký 128 byte.
- Trên Backend:
  - **Flyway `V5__card_public_key.sql`:** Thêm cột `public_key TEXT NULL` vào bảng `cards` (lưu chuỗi Base64 chuẩn X.509 `SubjectPublicKeyInfo` DER).
  - Khi `issueCard` / `overwriteCard`: Backend gọi `INS_GET_PUBLIC_KEY`, dựng `RSAPublicKey` (Java `KeyFactory`), mã hóa Base64 lưu vào `cards.public_key`.
  - **Xác thực Challenge–Response (`CardGatewayService.authenticateCardChallenge`):** Sinh 32 byte ngẫu nhiên (`SecureRandom`), gửi `INS_SIGN_CHALLENGE` xuống thẻ, lấy `cards.public_key` từ DB và verify chữ ký bằng `SHA256withRSA`.
  - Gọi xác thực trước mọi hành động thẻ tại Kiosk (`createPin`, `verifyPin`, `changePin`, `saveInfo`, `uploadAvatar`, `rentVehicle`, `returnVehicle`) và hiển thị trạng thái **“Đã xác thực RSA”** trên giao diện.

### 2.4. Ghi đè thông tin thẻ cũ/mới (`INS_ISSUE_CARD` với `P1 = 0x01`)
- Trên `EMobilityApplet`:
  - `P1 = 0x00`: Phát hành trên phôi trắng (hành vi hiện tại — từ chối nếu đã phát hành).
  - `P1 = 0x01`: **Ghi đè thẻ đã phát hành** — yêu cầu thẻ không đang thuê xe (`rentalStatus == RENTAL_IDLE`); xóa sạch PIN cũ, ảnh cũ, sinh cặp khóa RSA mới, sinh Master Key mới, gán `cardUid` mới, PUK mới, thông tin & hạng thẻ mới.
- Trên Backend (`POST /api/staff/cards/overwrite`):
  - Kiểm tra thẻ đang cắm thuộc phạm vi trạm của nhân viên (`403` nếu khác trạm) và không có phiên thuê `ACTIVE`.
  - Đánh dấu bản ghi thẻ cũ trong DB là `DELETED` (giữ nguyên lịch sử chuyến đi & audit log).
  - Sinh mã thẻ mới theo `Đơn vị + Ngày + Thứ tự` (`ST01-261218-0002`), ghi đè xuống chip (`P1 = 0x01`), đọc `public_key` mới lưu bản ghi `cards` mới, ghi audit log `OVERWRITE_CARD`.
- Trên Frontend (`/staff` → `CardSupportPanel.tsx`):
  - Thêm mục **“Ghi đè / Cấp lại thẻ mới”** ngay dưới khu vực hỗ trợ thẻ đã phát hành để nhân viên nhập thông tin chủ thẻ mới và ghi đè trực tiếp lên phôi thẻ đang cắm.

---

## 3. Kế hoạch kiểm thử
1. **JavaCard Applet (`ant all` + `emobility-applet.jar`):**
   - Cập nhật & bổ sung test suite trên `jCardSim`:
     - Kiểm tra `INS_GET_STATUS` trả về 16B `cardUid` theo định dạng `ST01-261218-0001`.
     - Kiểm tra mã hóa AES Master Key + bọc `KDF(PIN)` / `KDF(PUK)`: xác minh đọc/ghi thông tin & ảnh sau `VERIFY_PIN`, sau `CHANGE_PIN`, và đặc biệt sau luồng **quên PIN → `UNBLOCK_PIN(PUK)` → `CREATE_PIN(PIN mới)` vẫn giải mã được nguyên vẹn thông tin & ảnh cũ**.
     - Kiểm tra `INS_GET_PUBLIC_KEY` + `INS_SIGN_CHALLENGE` verify thành công bằng Java `Signature("SHA256withRSA")`.
     - Kiểm tra `INS_ISSUE_CARD (P1=0x01)` ghi đè thẻ cũ thành công (sinh khóa RSA & Master Key mới) và chặn ghi đè khi đang thuê xe.
   - Đóng gói lại `backend/libs/emobility-applet.jar` từ `build/applet-classes` và build `build/emobility.cap`.
2. **Backend (`mvn -f backend/pom.xml test`):**
   - Kiểm tra Flyway `V5`, lưu `cards.public_key`, định dạng mã thẻ `STxx-YYMMDD-NNNN`, xác thực RSA Challenge–Response ở Kiosk (pass khi khớp key, fail khi key giả mạo), và luồng `POST /api/staff/cards/overwrite`.
3. **Frontend (`npm --prefix frontend test` & `npm --prefix frontend run build`):**
   - Hiển thị trạng thái bảo mật (`RSA + AES-128`) & form ghi đè thẻ trên `/staff`, đảm bảo build sạch.
