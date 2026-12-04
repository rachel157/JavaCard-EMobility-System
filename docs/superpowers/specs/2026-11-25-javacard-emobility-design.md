# Thiết kế Hệ thống JavaCard E-Mobility (Thẻ thông minh Thuê Xe điện & Đổi Pin)

- **Ngày:** 2026-11-25 *(Cập nhật lộ trình thực hiện: 2026-12-04)*
- **Thư mục dự án:** `D:\bai_thuc_hanh_smart_card\JavaCard-EMobility-System` (độc lập 100%, không liên kết hay chỉnh sửa `bai_tap_1`)
- **Trạng thái triển khai hiện tại trên nhánh `main`:**
  1. **Milestone 1 (30/11/2026) — Đã xong:** PIN/PUK (`OwnerPIN`), Lưu/Đọc hồ sơ UTF-8 + Hạng thẻ trên EEPROM, Kiosk nền & APDU Inspector (`BAO_CAO_LAN_1.md`).
  2. **Chặng Lõi Thuê & Trả xe (04/12/2026) — Đã xong:** Triển khai `UInt32Util.java` + 3 lệnh `INS 0x30`, `0x31`, `0x33` tính cước & chiết khấu trực tiếp trên chip + Tab 2 Kiosk & `RentalTest`. *(Đặc tả chi tiết giai đoạn này xem tại [2026-12-04-rental-core-design.md](2026-12-04-rental-core-design.md)).*
  3. **Chặng Hoàn thiện (Milestone 2) — Đang tiếp tục theo tài liệu tổng thể dưới đây:** AES Key Wrapping, mã hóa AES-128 hồ sơ + ảnh phân mảnh, `INS 0x32 (SWAP_BATTERY)` + Eco-Points, Ví điện tử 32-bit, Chữ ký số RSA-1024 (`16B challenge` + `128B rsaSig`), Atomic Rollback (`P1=0xFF`) và Ring Buffer 5 giao dịch.

---

## 1. Mục tiêu & Bối cảnh (Intent & Why)

Dự án được xây dựng cho **môn học Lập trình Thẻ thông minh (Smart Card / Java Card)**. Thành công của dự án được đo bằng việc **demo trơn tru, trực quan và đầy đủ toàn bộ 8 nhóm chức năng nghiệp vụ & bảo mật** của hệ thống thẻ thông minh thuê xe điện và đổi pin nhanh trước giảng viên, đồng thời vẫn tuân thủ đúng chuẩn lập trình Java Card (đóng gói được file `.cap` đã xác minh off-card).

### Goals (Mục tiêu bắt buộc)
1. **Xác thực PIN & Khôi phục PUK:** Mã PIN chủ thẻ tự động khóa sau 3 lần nhập sai; Quản trị viên khôi phục thẻ an toàn bằng mã PUK mà không làm mất dữ liệu cá nhân đã mã hóa.
2. **AES Key Wrapping đổi PIN tức thì:** Sinh Master Key (MK) AES-128 ngẫu nhiên trên chip, bọc MK bằng khóa dẫn xuất từ PIN (`Wrapped_MK_PIN`) và từ PUK (`Wrapped_MK_PUK`). Đổi PIN chỉ giải bọc và bọc lại 16 byte MK, không mã hóa lại hồ sơ và ảnh chân dung.
3. **Hồ sơ cá nhân, Ảnh chân dung mã hóa AES-128 & Phân hạng thẻ:** Lưu và cập nhật mã KH, họ tên (hỗ trợ tiếng Việt UTF-8), ngày sinh, CCCD/GPLX và ảnh chân dung (nén JPEG, truyền theo mảnh/chunk) được mã hóa AES-128 bằng MK trên chip; phân hạng thẻ (`Thường`, `Vé tháng`, `VIP`).
4. **Quản lý Thuê/Trả xe & Tính cước trên chip:** Lưu trực tiếp trên chip trạng thái thuê, mã xe, mã seri pin, thời gian nhận xe; khi trả xe chip tự tính thời lượng, cước phí và áp dụng chiết khấu theo hạng thẻ.
5. **Đổi pin nhanh & Eco-Points:** Đối chiếu chính xác mã seri pin đang gắn trên chip (từ chối nếu sai seri); kiểm tra dung lượng pin trả `>= 15%` để cộng điểm Eco-Points; cho phép đổi Eco-Points sang tiền cộng vào ví.
6. **Ví điện tử, Giao dịch nguyên tử & Chữ ký số:** Nạp tiền và thanh toán cước bọc trong `JCSystem` Atomic Transaction (đảm bảo rollback toàn bộ nếu bị ngắt đột ngột), kết hợp chữ ký số mật mã khóa công khai (RSA-1024) tạo trên chip và được Kiosk xác minh bằng Public Key.
7. **On-Card Transaction Log (5 giao dịch xoay vòng):** Lưu tối đa 5 giao dịch gần nhất (loại giao dịch, số tiền, số dư sau GD, thời gian) trực tiếp trong EEPROM bằng cấu trúc Ring Buffer xoay vòng.
8. **Phần mềm Kiosk tự động trên máy tính:** Giao diện Web Kiosk hiện đại kết nối tới Java Backend cục bộ để demo toàn bộ luồng Khách hàng & Quản trị viên, kèm bảng soi gói lệnh APDU/chữ ký số trực tiếp.

### Non-Goals (Không nằm trong phạm vi)
- Không kết nối máy chủ cloud, cổng thanh toán thật (VNPay/MoMo) hay hệ quản trị CSDL nặng (MySQL/PostgreSQL).
- Không quản lý giao tiếp phần cứng IoT thật với khóa xe điện hay tủ pin vật lý (trạm Kiosk mô phỏng danh sách xe và tủ pin cục bộ).
- Không triển khai Secure Messaging (SCP02/SCP03) ở tầng kênh truyền ngoài các yêu cầu mật mã đã nêu (PIN/PUK, AES Key Wrapping, AES-128 dữ liệu, chữ ký số RSA giao dịch).

### Anti-Goals (Những lỗi sẽ làm hỏng buổi demo dù code biên dịch được)
- **Mất dữ liệu khi khôi phục PUK hoặc khi đổi PIN:** Nếu chỉ bọc MK bằng PIN mà quên bọc bản sao bằng PUK, Admin mở khóa thẻ xong sẽ không giải mã được hồ sơ/ảnh cũ.
- **Tràn số 16-bit (`short`):** Java Card Classic 3.0.4 không hỗ trợ `int` mặc định; dùng `short` (tối đa 32.767) cho tiền VND hoặc Unix timestamp sẽ gây sai số/tràn số ngay lập tức.
- **Dùng thuật toán crypto mà `jcardsim-3.0.4.jar` không hỗ trợ:** Dẫn đến `CryptoException.NO_SUCH_ALGORITHM` lúc chạy demo.
- **Phụ thuộc phần cứng/mạng khi demo trên lớp:** Nếu đòi cài Node.js, internet CDN hoặc bắt buộc phải có đầu đọc thẻ vật lý thì dễ gặp sự cố môi trường khi chấm bài.

---

## 2. Ràng buộc Môi trường & Kỹ thuật (Constraints)

Qua kiểm tra môi trường thực tế trên máy:
- **Độc lập thư mục:** Toàn bộ mã nguồn, cấu hình build, dữ liệu trạm và tài liệu nằm hoàn toàn trong `D:\bai_thuc_hanh_smart_card\JavaCard-EMobility-System`. Không dùng chung file hay sửa đổi bất kỳ gì trong `bai_tap_1`.
- **Bộ công cụ sẵn có trên máy:**
  - JDK 8 (`C:\jdk1.8.0`), bao gồm `javax.smartcardio` và `com.sun.net.httpserver.HttpServer`.
  - Apache Ant 1.10.14 (`ant` sẵn trên PATH).
  - Oracle Java Card SDK 3.0.4 (`D:\JavaCard\oracle_javacard_sdks\jc304_kit`).
  - `jcardsim-3.0.4.jar` và `ant-javacard.jar` tại `D:\JavaCard\lib\`.
  - Đường dẫn SDK được tách ra file cấu hình `local.properties` (có mặc định trỏ tới `D:\JavaCard\...`) để dễ đổi nếu mang sang máy khác.
- **Ràng buộc đã kiểm chứng bằng bytecode trên `jcardsim-3.0.4.jar` và `jc304_kit`:**
  1. **Kiểu dữ liệu Java Card Classic 3.0.4:** Không dùng `int`, `long`, `float`, `String`, `java.util.*` trong mã Applet; mọi giá trị tiền tệ (VND), điểm thưởng và timestamp 32-bit được xử lý bằng mảng `byte[4]` unsigned big-endian qua lớp tiện ích thuần `byte`/`short`.
  2. **AES Cipher:** `jcardsim-3.0.4.jar` chỉ hỗ trợ `Cipher.ALG_AES_BLOCK_128_CBC_NOPAD` (13) và `ALG_AES_BLOCK_128_ECB_NOPAD` (14), **không hỗ trợ** `ALG_AES_CBC_PKCS5` (24). Do đó Applet dùng `ALG_AES_BLOCK_128_CBC_NOPAD` kết hợp padding PKCS#7 tự cài đặt trên chip (chạy đồng nhất 100% trên cả jCardSim lẫn thẻ thật).
  3. **Chữ ký số:** `jcardsim-3.0.4.jar` hỗ trợ `KeyPair.ALG_RSA_CRT` (`LENGTH_RSA_1024`) và `Signature.ALG_RSA_SHA_PKCS1` (SHA-1 with RSA PKCS#1 v1.5), **không hỗ trợ** `ALG_RSA_SHA_256_PKCS1` (40). Do đó dùng **RSA-1024 + `ALG_RSA_SHA_PKCS1`** (phía Java SE Kiosk xác minh bằng `Signature.getInstance("SHA1withRSA")`). Chữ ký đúng 128 byte, vừa gọn 1 gói short APDU.
  4. **Hash dẫn xuất khóa:** `MessageDigest.ALG_SHA_256` được hỗ trợ đầy đủ trên cả `jc304_kit` và `jcardsim-3.0.4.jar`.
  5. **Atomic Transaction trên jCardSim:** `JCSystem.beginTransaction()` / `commitTransaction()` / `abortTransaction()` quản lý đúng `transactionDepth` và hoạt động nguyên tử thật trên phần cứng JCRE, nhưng `SimulatorRuntime` của `jcardsim-3.0.4.jar` không tự hoàn tác mảng Java trong RAM khi `abortTransaction()` được gọi. Vì vậy, ngoài việc bọc chuẩn `JCSystem.beginTransaction/commitTransaction/abortTransaction`, Applet bổ sung cơ chế lưu snapshot tạm trước khi ghi để khi mô phỏng ngắt giao dịch (`abortTransaction`) trên jCardSim, số dư/trạng thái thuê/log vẫn hoàn tác nguyên vẹn 100%.
  6. **APDU chuẩn độ dài ngắn (Short APDU, `Lc <= 255`, `Le <= 255`):** Không dùng Extended APDU để tương thích tối đa với cả jCardSim lẫn mọi đầu đọc/thẻ JCOP thật.
  7. **Offline 100%:** Giao diện Web Kiosk dùng HTML5/CSS3/Vanilla JS thuần, không phụ thuộc CDN mạng hay Node.js/npm.

---

## 3. Các Phương án đã Cân nhắc (Approaches)

| Phương án | Mô tả | Đánh đổi |
|---|---|---|
| **Phương án A:** Applet JC 3.0.4 + Kiosk Java Swing (jCardSim & PC/SC) | App desktop Swing thuần JDK 8, nhúng trực tiếp jCardSim và hỗ trợ chuyển sang PC/SC. | Dễ debug một tiến trình, ít code nối, nhưng giao diện Swing truyền thống kém ấn tượng khi trình chiếu mô phỏng Kiosk tự động. |
| **Phương án B (Đã chọn):** Applet JC 3.0.4 + Web Kiosk (HTML/CSS/JS) + Java Backend cục bộ (jCardSim & PC/SC) | Applet chuẩn JC 3.0.4 (xuất `.cap`), chạy song song một HTTP server nhẹ bằng JDK 8 (`HttpServer`) quản lý thẻ (`jCardSim` hoặc đầu đọc thật `PC/SC`), phục vụ giao diện Web Kiosk cảm ứng hiện đại 100% offline. | Thêm lớp REST JSON nhẹ giữa Web và Java Backend, nhưng đổi lại giao diện Kiosk rất trực quan, chuyên nghiệp khi demo trước giảng viên, dễ hiển thị bảng soi APDU/Crypto realtime mà vẫn giữ nguyên 100% chuẩn JavaCard ở lớp dưới. |
| **Phương án C:** Thuần thẻ vật lý / JCIDE + App PC/SC | Chỉ build `.cap` nạp vào JCIDE/thẻ thật và kết nối qua PC/SC. | Phụ thuộc phần cứng đầu đọc/bridge JCIDE lúc demo; khó kiểm thử tự động và khó trình diễn rollback giao dịch nguyên tử. |

**Lý do chọn Phương án B:** Người dùng chọn **Phương án B** nhằm đạt bản demo môn học trực quan, ấn tượng như một trạm Kiosk xe điện thực tế, chạy 100% độc lập trên máy bằng JDK 8 + Ant sẵn có (hỗ trợ cả giả lập jCardSim mặc định lẫn chuyển sang đầu đọc thẻ thật PC/SC khi cần).

---

## 4. Thiết kế Kiến trúc Tổng thể

### 4.1. Sơ đồ kiến trúc 3 tầng

```text
+-------------------------------------------------------------------+
|  Tầng 1: Web Kiosk UI (HTML5 / CSS3 / Vanilla JS - Offline)       |
|  - Chế độ Khách hàng (Kiosk xe điện) | Chế độ Quản trị (Admin)    |
|  - Bảng soi APDU Hex, Trạng thái RSA Signature & Proof Key Wrap   |
|  - Công tắc: Giả lập (jCardSim) <-> Thẻ thật (PC/SC)              |
+---------------------------------+---------------------------------+
                                  | HTTP REST JSON (localhost:8080)
+---------------------------------v---------------------------------+
|  Tầng 2: Java Kiosk Backend (JDK 8 built-in HttpServer)           |
|  - KioskApiHandler (REST endpoints cho User / Admin / System)     |
|  - EMobilityCardClient (đóng gói APDU, chunk ảnh, verify RSA)     |
|  - CardTransport (interface)                                      |
|      ├── JCardSimTransport (mặc định, hỗ trợ cắm/rút/reset thẻ)   |
|      └── PcscCardTransport (javax.smartcardio cho đầu đọc thật)   |
|  - StationStore (lưu JSON cục bộ: Public Keys, danh sách xe/pin)  |
+---------------------------------+---------------------------------+
                                  | ISO 7816-4 Short APDU (CLA=0x80)
+---------------------------------v---------------------------------+
|  Tầng 3: JavaCard Applet (EMobilityApplet - JC 3.0.4 Classic)     |
|  - AID Package: 45:4D:4F:42:00:01  | Applet: 45:4D:4F:42:00:01:01 |
|  - PIN/PUK + AES-128 Key Wrapping (MK chỉ tồn tại trong RAM tạm)  |
|  - Profile & Avatar mã hóa AES-128-CBC + Card Tier                |
|  - Rental & Battery Swap Engine + Eco-Points + 32-bit Wallet      |
|  - RSA-1024 Signer + Atomic Transaction + 5-Slot Ring Buffer Log  |
+-------------------------------------------------------------------+
```

### 4.2. Cấu trúc thư mục dự án (độc lập hoàn toàn)

```text
D:\bai_thuc_hanh_smart_card\JavaCard-EMobility-System\
├── build.xml                         # Apache Ant: compile, cap, test, run-kiosk, all, clean
├── local.properties                  # Đường dẫn SDK mặc định (D:/JavaCard/...)
├── bin\                              # Script chạy nhanh Windows (.ps1 / .bat)
│   ├── build_cap.ps1                 # Build & verify file build/emobility.cap
│   ├── run_tests.ps1                 # Chạy bộ test tự động jCardSim
│   └── start_kiosk.ps1               # Khởi chạy Kiosk Backend + mở trình duyệt
├── applet\src\com\emobility\applet\  # Mã nguồn thuần Java Card 3.0.4 Classic
│   ├── EMobilityApplet.java          # Applet chính & điều phối APDU
│   ├── ApduConstants.java            # Hằng số CLA, INS, SW, kích thước bộ đệm
│   ├── CryptoManager.java            # Key Wrapping, AES-128-CBC + PKCS#7, RSA-1024
│   ├── UInt32Util.java               # Phép toán 32-bit unsigned trên byte[4] (cộng/trừ/nhân/chia/so sánh)
│   └── TransactionLog.java           # Ring Buffer 5 giao dịch trên EEPROM
├── kiosk\src\com\emobility\kiosk\    # Backend Java SE (JDK 8)
│   ├── KioskServerMain.java          # Khởi tạo HttpServer localhost:8080 & phục vụ file tĩnh
│   ├── transport\
│   │   ├── CardTransport.java        # Interface kết nối thẻ (transmit, connect, disconnect, reset)
│   │   ├── JCardSimTransport.java    # Giả lập jCardSim 3.0.4 (hỗ trợ gắn/rút thẻ & log APDU)
│   │   └── PcscCardTransport.java    # Kết nối đầu đọc PC/SC thật qua javax.smartcardio
│   ├── client\
│   │   ├── EMobilityCardClient.java  # Đóng/mở gói APDU, phân mảnh ảnh, verify chữ ký RSA
│   │   └── ApduTrace.java            # Ghi lại lịch sử C-APDU / R-APDU hex cho UI inspector
│   ├── store\
│   │   └── StationStore.java         # Lưu trữ cục bộ (data/station-store.json): PublicKey, xe, pin
│   └── api\
│       ├── KioskApiHandler.java      # Bộ xử lý REST API (/api/*)
│       └── MiniJson.java             # Parser/Serializer JSON gọn nhẹ thuần JDK 8 (không cần thư viện ngoài)
├── kiosk\web\                        # Giao diện Web Kiosk 100% offline
│   ├── index.html
│   ├── styles.css
│   └── app.js
├── test\src\com\emobility\test\      # Bộ kiểm thử tự động trên jCardSim
│   ├── TestRunner.java
│   ├── TestContext.java
│   └── suites\                       # Test riêng từng nhóm: Auth/KeyWrap, Profile/Avatar, Rental/Battery, Wallet/RSA/Atomic, TxLog
├── data\                             # Dữ liệu runtime của trạm (station-store.json)
├── docs\superpowers\specs\           # Tài liệu thiết kế
└── build\                            # Sản phẩm build (emobility.cap, classes, test-report.txt)
```

---

## 5. Thiết kế Chi tiết Tầng Applet (On-Card)

### 5.1. Chính sách Xác thực & Mô hình Phiên (Session & Access Control)
- **User PIN (`userPin`):** `OwnerPIN(3, 8)` — độ dài 4 đến 8 ký tự số ASCII. Sai 3 lần liên tiếp → tự động khóa (`triesRemaining == 0`, trả `0x6983`).
- **Admin PUK (`adminPuk`):** `OwnerPIN(5, 8)` — độ dài 8 ký tự số ASCII. Dùng cho quản trị viên mở khóa PIN, đổi hạng thẻ và cập nhật hồ sơ hỗ trợ.
- **Transient Master Key (`transientMk`):** Đối tượng `AESKey` kiểu `KeyBuilder.TYPE_AES_TRANSIENT_DESELECT`, `LENGTH_AES_128`. Khóa chủ giải bọc chỉ tồn tại trong RAM phiên làm việc và tự xóa trắng khi rút thẻ, reset thẻ hoặc gọi `INS_LOGOUT`.
- **Ma trận quyền:**
  - `INS_ISSUE_CARD`: Chỉ chạy khi thẻ chưa khởi tạo (`isIssued == false`). Sinh MK, bọc MK theo PIN & PUK, sinh cặp khóa RSA-1024, thiết lập hạng thẻ ban đầu.
  - `INS_VERIFY_PIN`: Xác thực `userPin`, giải bọc `MK` từ `wrappedMkByPin` vào `transientMk`, mở phiên Khách hàng.
  - `INS_VERIFY_PUK`: Xác thực `adminPuk`, giải bọc `MK` từ `wrappedMkByPuk` vào `transientMk`, mở phiên Quản trị.
  - `INS_UNBLOCK_PUK`: Xác thực `adminPuk` (trong chính lệnh hoặc phiên Admin), giải bọc `MK` từ `wrappedMkByPuk`, đặt lại `userPin` mới (reset bộ đếm sai về 3), sinh `pinSalt`/`pinIv` mới và bọc lại `wrappedMkByPin` trong Atomic Transaction.
  - `INS_CHANGE_PIN`: Yêu cầu xác thực PIN cũ, giải bọc `MK`, cập nhật `userPin` mới, sinh `pinSalt`/`pinIv` mới và bọc lại `wrappedMkByPin` trong Atomic Transaction. **Không chạm vào `profileCipherBuf` và `avatarCipherBuf`.**
  - `INS_SET_PROFILE`, `INS_AVATAR_UPLOAD_*`, `INS_GET_PROFILE`, `INS_AVATAR_DOWNLOAD_*`: Yêu cầu `transientMk.isInitialized()` (tức là Khách hàng đã `VERIFY_PIN` hoặc Admin đã `VERIFY_PUK`).
  - `INS_SET_TIER`: Chỉ cho phép khi `adminPuk.isValidated()` (chống khách tự nâng hạng VIP).
  - `INS_TOP_UP`, `INS_RENT_VEHICLE`, `INS_SWAP_BATTERY`, `INS_RETURN_VEHICLE`, `INS_REDEEM_POINTS`, `INS_GET_TX_LOGS`: Yêu cầu `userPin.isValidated()`.
  - `INS_GET_CARD_STATUS`, `INS_GET_PUBLIC_KEY`, `INS_GET_CRYPTO_PROOF`: Đọc công khai (không lộ dữ liệu nhạy cảm; `GET_CRYPTO_PROOF` chỉ trả về `wrappedMkByPin` + 16 byte đầu/hash của `profileCipherBuf` & `avatarCipherBuf` để minh chứng trực quan cơ chế Key Wrapping).

### 5.2. Cơ chế Mật mã học Chi tiết
1. **Dẫn xuất khóa KEK (Key Encryption Key):**
   - `KEK = SHA-256(secretBytes || salt16)[0..15]` (16 byte đầu làm khóa AES-128 tạm trong RAM).
2. **AES-128 Key Wrapping:**
   - Khi phát hành: sinh `MK` (16 byte) bằng `RandomData.ALG_SECURE_RANDOM`.
   - `wrappedMkByPin = AES-128-CBC-NOPAD(KEK_PIN, pinIv, MK)` (16 byte).
   - `wrappedMkByPuk = AES-128-CBC-NOPAD(KEK_PUK, pukIv, MK)` (16 byte).
   - Khi xác thực PIN/PUK thành công: dẫn xuất `KEK`, giải mã 16 byte `wrappedMk` vào `transientMk`, xóa ngay vùng đệm `KEK` tạm trong RAM.
3. **Mã hóa Hồ sơ cá nhân (AES-128-CBC + PKCS#7):**
   - Dữ liệu thô đóng gói theo cấu trúc độ dài tiền tố:
     `[1B idLen][idBytes <=20][1B nameLen][nameUtf8 <=64][1B dobLen][dob <=12][1B cccdLen][cccd <=20]` (tối đa 120 byte plaintext).
   - Thêm padding PKCS#7 (1..16 byte) thành bội số của 16 (tối đa 128 byte ciphertext).
   - Sinh 16 byte `profileIv` ngẫu nhiên mỗi lần ghi, mã hóa bằng `transientMk` (`ALG_AES_BLOCK_128_CBC_NOPAD`) vào `profileCipherBuf[144]`.
4. **Mã hóa Ảnh chân dung phân mảnh (Chunked AES-128-CBC):**
   - Bộ đệm EEPROM: `avatarCipherBuf[8192]` (chứa được ảnh JPEG tới ~8 KB — đủ hiển thị sắc nét cỡ 160×160 đến 200×200 pixel trên Web Kiosk, vừa vặn bộ nhớ thẻ thật).
   - Kích thước mỗi mảnh truyền qua APDU: **192 byte** (= 12 block AES, vừa gọn short APDU `<= 255 byte`).
   - Upload:
     - `INS_AVATAR_UPLOAD_INIT`: sinh `stagingAvatarIv[16]`, reset `stagingOffset = 0`.
     - `INS_AVATAR_UPLOAD_CHUNK (P1 = chunkIndex, P2 = isLast)`:
       - Mảnh không cuối (`P2 = 0`) bắt buộc dài đúng 192 byte; mảnh cuối (`P2 = 1`) dài `1..192` byte, Applet tự đệm PKCS#7 thành bội số của 16 (tối đa 208 byte).
       - IV của mảnh 0 là `stagingAvatarIv`; IV của mảnh `k > 0` là 16 byte ciphertext cuối của mảnh `k - 1` đọc ngay từ `avatarCipherBuf`.
       - Khi `P2 = 1`, cập nhật nguyên tử `avatarPlainLen`, `avatarCipherLen`, `avatarIv`.
   - Download:
     - `INS_AVATAR_INFO`: trả về `[2B plainLen][2B cipherLen][2B chunkSize=192]`.
     - `INS_AVATAR_DOWNLOAD_CHUNK (P1 = chunkIndex)`: giải mã mảnh `chunkIndex` (192 byte ciphertext hoặc phần dư cuối cùng) bằng `transientMk` với IV tương ứng (`avatarIv` nếu mảnh 0, hoặc 16 byte ciphertext liền trước), gỡ padding PKCS#7 ở mảnh cuối rồi trả plaintext JPEG về Kiosk.
5. **Chữ ký số RSA-1024:**
   - Sinh một lần lúc phát hành: `KeyPair(KeyPair.ALG_RSA_CRT, KeyBuilder.LENGTH_RSA_1024)`.
   - `INS_GET_PUBLIC_KEY`:
     - `P1 = 0x00`: trả 128 byte Modulus (`RSAPublicKey.getModulus`).
     - `P1 = 0x01`: trả Exponent (3 byte `01 00 01`, `RSAPublicKey.getExponent`).
   - Ký giao dịch (`Signature.ALG_RSA_SHA_PKCS1`): mọi lệnh giao dịch quan trọng (`TOP_UP`, `RENT_VEHICLE`, `SWAP_BATTERY`, `RETURN_VEHICLE`, `REDEEM_POINTS`) đều nhận `16 byte challenge` ngẫu nhiên từ Kiosk (chống phát lại - replay attack). Sau khi commit giao dịch, chip xây dựng gói biên lai cố định chứa `(cardUid || txSeq || txType || timestamp || các tham số số tiền/xe/pin/số dư mới || challenge16)` và ký ra **128 byte chữ ký** trả kèm trong Response APDU. Kiosk tự dựng lại đúng payload đó và xác minh bằng `PublicKey` đã lưu của thẻ.

### 5.3. Quy tắc Nghiệp vụ (Đề xuất mặc định — bạn có thể chỉnh lại nếu muốn)
*Các thông số dưới đây là đề xuất mặc định của người thiết kế để đảm bảo số liệu đẹp, dễ kiểm nhẩm khi demo:*
- **Định danh thẻ (`cardUid`):** 8 byte ngẫu nhiên sinh lúc phát hành (giúp Kiosk tra cứu đúng Public Key trong `station-store.json`).
- **Đơn vị tiền tệ:** VND nguyên dương lưu trong `byte[4]` unsigned (hỗ trợ tối đa `50,000,000 VND`, trần ví chống tràn).
- **Hạng thẻ & Chiết khấu:**
  - `0x00` — **Thường (Standard):** giảm **0%**.
  - `0x01` — **Vé tháng (Monthly):** giảm **20%**.
  - `0x02` — **VIP:** giảm **40%**.
- **Tính cước thuê xe trực tiếp trên chip:**
  - Đơn giá cơ bản: **5,000 VND / block 15 phút** (= 20,000 VND/giờ), làm tròn lên tối thiểu 1 block (ví dụ thuê 1 phút tính 1 block = 5,000 VND; thuê 65 phút = 5 block = 25,000 VND).
  - Áp dụng chiết khấu theo hạng thẻ: `finalFee = grossFee * (100 - discountPercent) / 100`.
  - Số dư tối thiểu để bắt đầu thuê xe: **10,000 VND** (đảm bảo ví có tiền trả cước tối thiểu).
- **Đổi pin nhanh & Eco-Points:**
  - Phí đổi pin tại trạm: **0 VND** (tập trung kiểm tra khớp seri pin và thưởng Eco-Points).
  - Điều kiện cộng điểm: dung lượng pin trả `returnedSocPercent >= 15` → cộng **+10 Eco-Points**; nếu `< 15` → cộng **0 điểm** (vẫn cho đổi pin nếu khớp seri, nhưng cảnh báo pin cạn kiệt không đạt tiêu chuẩn thưởng).
  - Tỷ lệ quy đổi điểm sang tiền ví: **1 Eco-Point = 1,000 VND** (ví dụ 10 điểm = 10,000 VND).
- **Nhật ký giao dịch trên EEPROM (`TransactionLog`):**
  - Đúng **5 bản ghi xoay vòng (Ring Buffer)**, mỗi bản ghi 13 byte: `[1B txType][4B amountVnd][4B balanceAfter][4B timestamp]`.
  - Các loại giao dịch ghi log: `0x01 = Nạp tiền`, `0x02 = Thanh toán thuê xe`, `0x03 = Đổi pin`, `0x04 = Đổi Eco-Points`.
- **Mô phỏng ngắt giao dịch (Demo Atomic Transaction):**
  - Các lệnh `INS_TOP_UP` và `INS_RETURN_VEHICLE` hỗ trợ cờ `P1 = 0xFF` (chế độ test lỗi đột ngột): chip mở `JCSystem.beginTransaction()`, cập nhật số dư/trạng thái, sau đó cố ý ném lỗi mô phỏng rút thẻ trước khi commit → gọi `JCSystem.abortTransaction()` + khôi phục snapshot dự phòng (để hoạt động chuẩn trên cả jCardSim lẫn thẻ thật), trả về `SW_TX_ABORTED = 0x6F01`. Trên UI Kiosk có công tắc bật chế độ này để demo trực tiếp cho giảng viên thấy số dư, trạng thái thuê và 5 log giữ nguyên 100%.

### 5.4. Bảng Đặc tả Lệnh APDU Đích Hoàn thiện (`CLA = 0x80`)

> **Lưu ý tiến độ hiện hành (04/12/2026):** Ở giai đoạn **Lõi Thuê & Trả xe** đang demo trên nhánh `main`, bộ lệnh `GET_STATUS (0x01)`, `GET_RENTAL_STATE (0x30)`, `RENT_VEHICLE (0x31)` và `RETURN_VEHICLE (0x33)` chưa gắn Ví điện tử và Chữ ký RSA (chưa kèm `16B challenge` và `128B rsaSig`, biên lai `RETURN_VEHICLE` trả trực tiếp 22 byte cước & chiết khấu). Xem định dạng gói APDU hiện hành tại [2026-12-04-rental-core-design.md](2026-12-04-rental-core-design.md). Bảng dưới đây là đặc tả đích khi tích hợp đầy đủ cả Ví + RSA ở Milestone 2.

| Nhóm | Tên lệnh | `INS` | `P1 / P2` | Dữ liệu gửi (C-APDU) | Dữ liệu trả về (R-APDU) |
|---|---|---|---|---|---|
| **Hệ thống** | `GET_CARD_STATUS` | `0x01` | `00 / 00` | — | `[1B isIssued][8B cardUid][1B pinTries][1B pukTries][1B authFlags][1B tier][1B rentalStatus][4B balance][4B ecoPoints][4B txSeq][1B hasProfile][2B avatarPlainLen]` |
| | `ISSUE_CARD` | `0x02` | `tier / 00` | `[1B pinLen][pin][1B pukLen][puk]` | `[8B cardUid]` |
| | `LOGOUT` | `0x03` | `00 / 00` | — | `90 00` |
| | `GET_PUBLIC_KEY` | `0x04` | `00=Mod / 01=Exp` | — | Modulus (128B) hoặc Exponent (3B) |
| | `GET_CRYPTO_PROOF` | `0x05` | `00 / 00` | — | `[16B wrappedMkByPin][16B profileIv][16B profileCipherPrefix][16B avatarIv][16B avatarCipherPrefix]` |
| **PIN / PUK** | `VERIFY_PIN` | `0x10` | `00 / 00` | `[pinBytes]` | `90 00` (hoặc `63 Cx` số lần còn, `69 83` đã khóa) |
| | `CHANGE_PIN` | `0x11` | `00 / 00` | `[1B oldLen][oldPin][1B newLen][newPin]` | `90 00` |
| | `VERIFY_PUK` | `0x12` | `00 / 00` | `[pukBytes]` | `90 00` |
| | `UNBLOCK_PUK` | `0x13` | `00 / 00` | `[1B pukLen][puk][1B newPinLen][newPin]` | `90 00` |
| **Hồ sơ & Ảnh** | `SET_PROFILE` | `0x20` | `00 / 00` | `[1B idLen][id][1B nameLen][name][1B dobLen][dob][1B cccdLen][cccd]` | `90 00` |
| | `GET_PROFILE` | `0x21` | `00 / 00` | — | Plaintext profile đã giải mã bằng MK |
| | `SET_TIER` | `0x22` | `tier / 00` | — | `90 00` (yêu cầu phiên Admin PUK) |
| | `AVATAR_UPLOAD_INIT` | `0x23` | `00 / 00` | `[2B totalPlainLen]` | `90 00` |
| | `AVATAR_UPLOAD_CHUNK` | `0x24` | `chunkIdx / isLast` | Mảnh JPEG (`<= 192B`) | `90 00` |
| | `AVATAR_INFO` | `0x25` | `00 / 00` | — | `[2B plainLen][2B cipherLen][2B chunkSize]` |
| | `AVATAR_DOWNLOAD_CHUNK` | `0x26` | `chunkIdx / 00` | — | Mảnh JPEG đã giải mã (`<= 192B`) |
| **Xe & Pin** | `GET_RENTAL_STATE` | `0x30` | `00 / 00` | — | `[1B status][4B checkoutTs][1B vehLen][vehId][1B batLen][batSerial]` |
| | `RENT_VEHICLE` | `0x31` | `00 / 00` | `[4B ts][1B vehLen][vehId][1B batLen][batSerial][16B challenge]` | `[4B txSeq][4B balance][128B rsaSig]` |
| | `SWAP_BATTERY` | `0x32` | `00 / 00` | `[4B ts][1B socPct][1B oldLen][oldBat][1B newLen][newBat][16B challenge]` | `[4B txSeq][1B ptsAwarded][4B totalPts][128B rsaSig]` |
| | `RETURN_VEHICLE` | `0x33` | `00=Normal / FF=SimulateAbort` | `[4B returnTs][16B challenge]` | `[4B txSeq][4B durationSec][4B grossFee][4B finalFee][4B newBalance][128B rsaSig]` |
| **Ví & Log** | `TOP_UP` | `0x40` | `00=Normal / FF=SimulateAbort` | `[4B amountVnd][4B ts][16B challenge]` | `[4B txSeq][4B newBalance][128B rsaSig]` |
| | `REDEEM_POINTS` | `0x41` | `00 / 00` | `[4B points][4B ts][16B challenge]` | `[4B txSeq][4B vndAdded][4B newBalance][4B remainPts][128B rsaSig]` |
| | `GET_TX_LOGS` | `0x42` | `00 / 00` | — | `[1B count][4B txSeq][count * 13B entries newest-first]` |

**Mã trạng thái lỗi chuẩn (SW):** `9000` Thành công; `63Cx` Sai PIN/PUK còn `x` lần; `6982` Chưa xác thực; `6983` PIN/PUK đã bị khóa; `6985` Sai điều kiện trạng thái (ví dụ chưa phát hành, đang thuê/không thuê); `6A84` Tràn dung lượng bộ nhớ/vượt giới hạn; `6A90` Số dư ví không đủ; `6A91` Sai mã seri pin đối chiếu; `6A92` Điểm Eco-Points không đủ; `6F01` Giao dịch nguyên tử bị hủy & rollback an toàn.

---

## 6. Thiết kế Giao diện Web Kiosk & Kịch bản Demo

### 6.1. Bố cục Giao diện Kiosk (100% Offline HTML/CSS/JS)
- **Thanh trên cùng (Top Bar):**
  - Chọn nguồn thẻ: **`Giả lập (jCardSim)`** (mặc định) hoặc **`Thẻ thật (PC/SC)`** + danh sách đầu đọc.
  - Nút **`Cắm thẻ / Rút thẻ`**, nút **`Phát hành nhanh thẻ mẫu`** (tạo thẻ hoàn chỉnh có hồ sơ + ảnh mẫu + 200,000 VND chỉ bằng 1 click để tiện test nhanh), và chuyển tab **`Kiosk Khách hàng`** / **`Quản trị viên (Admin)`**.
- **Chế độ Kiosk Khách hàng:**
  - Màn hình chào & nhập mã PIN (hiển thị trực quan số lần thử còn lại `3/3`, tự báo khóa sau 3 lần sai).
  - Dashboard thẻ sau khi đăng nhập: Ảnh chân dung giải mã từ chip, Mã KH, Họ tên, Ngày sinh, CCCD/GPLX, Huy hiệu Hạng thẻ (`Thường / Vé tháng -20% / VIP -40%`), Số dư ví, Điểm Eco-Points, và Trạng thái xe đang thuê.
  - 6 thẻ tác vụ rõ ràng:
    1. **Thuê xe điện:** Chọn xe từ danh sách trạm (kèm seri pin gắn sẵn) → Ký RSA & ghi vào chip.
    2. **Đổi pin nhanh:** Nhập/chọn seri pin mang trả (có nút thử nhập sai seri để demo chống gian lận!), thanh trượt chọn `% dung lượng pin trả` (dễ demo cả `>= 15%` được +10 điểm và `< 15%` không được điểm), chọn pin mới từ tủ → Ký RSA & cập nhật chip.
    3. **Trả xe & Thanh toán:** Chọn thời gian thực hoặc cộng nhanh thời lượng mô phỏng (`+30p`, `+1h`, `+2h15p`) để demo tính cước & chiết khấu hạng thẻ ngay lập tức; có công tắc **Mô phỏng ngắt nguồn (Test Atomic Rollback)**.
    4. **Ví điện tử & Đổi Eco-Points:** Nạp tiền (có công tắc test Atomic Rollback) và đổi Eco-Points sang VND.
    5. **Lịch sử 5 giao dịch (On-Card Log):** Bảng hiển thị 5 dòng đọc trực tiếp từ EEPROM của thẻ; thực hiện giao dịch thứ 6 sẽ thấy rõ dòng cũ nhất bị xoay vòng ghi đè.
    6. **Hồ sơ & Đổi PIN tức thì:** Cập nhật thông tin/tải ảnh chân dung mới (tự resize Canvas thành JPEG `<= 6 KB`); đổi mã PIN kèm hộp **Bằng chứng AES Key Wrapping** so sánh trực tiếp `Wrapped_MK` (đổi hoàn toàn) với `Profile/Avatar Ciphertext` (giữ nguyên 100%).
- **Chế độ Quản trị viên (Admin):**
  - Phát hành thẻ mới (nhập hồ sơ, chọn ảnh chân dung, đặt PIN/PUK, chọn hạng thẻ, tự lưu Public Key của thẻ vào `data/station-store.json`).
  - Đăng nhập PUK → Mở khóa PIN bị khóa (`UNBLOCK_PUK`) và chứng minh mở khóa xong vẫn đọc lại nguyên vẹn hồ sơ & ảnh cũ.
  - Nâng/hạ hạng thẻ (`Thường / Vé tháng / VIP`).
- **Ngăn soi kỹ thuật (Live APDU & Security Inspector):**
  - Hiển thị từng cặp lệnh `C-APDU` / `R-APDU` dạng hex, mã `SW`, thời gian thực thi (ms) và huy hiệu xác thực **RSA-1024 Signature: VERIFIED**.

---

## 7. Kiểm thử & Xác minh (Verification Plan)

Dự án phải vượt qua 3 lớp kiểm chứng độc lập trước khi kết thúc:
1. **Biên dịch & Xác minh CAP chuẩn (`ant cap`):** `ant-javacard` biên dịch Applet bằng `jc304_kit` và chạy off-card bytecode verifier (`verify="true"`) xuất `build/emobility.cap` không lỗi, không cảnh báo.
2. **Bộ kiểm thử tự động trên jCardSim (`ant test`):** Kiểm tra toàn bộ đường đi chuẩn & các ca biên:
   - Khóa PIN sau 3 lần sai → từ chối truy cập → Admin mở khóa PUK → đọc lại đúng hồ sơ & ảnh cũ.
   - Đổi PIN → xác nhận `wrappedMkByPin` thay đổi nhưng `profileCipher` & `avatarCipher` giữ nguyên từng byte, và PIN mới giải mã đúng.
   - Upload/Download ảnh JPEG đa mảnh (nhiều KB, không chia hết 192 byte và chia hết 16 byte) → so khớp byte-by-byte với ảnh gốc.
   - Thuê xe → tính cước & chiết khấu đúng cho cả 3 hạng thẻ (Thường 0%, Vé tháng 20%, VIP 40%) → từ chối khi thiếu tiền.
   - Đổi pin: từ chối sai seri (`0x6A91`); đúng seri với pin `14%` (+0 điểm) và `15%` (+10 điểm); đổi điểm sang tiền ví chính xác.
   - Xác minh chữ ký số RSA-1024 bằng `java.security.Signature("SHA1withRSA")` cho mọi giao dịch, và kiểm tra đổi 1 byte payload làm verify thất bại.
   - Test Atomic Rollback (`P1 = 0xFF`) trên nạp tiền & trả xe: xác nhận số dư, trạng thái thuê và log giữ nguyên 100%.
   - Thực hiện 7 giao dịch liên tiếp → xác nhận `GET_TX_LOGS` trả về đúng 5 giao dịch gần nhất theo thứ tự mới nhất trước.
3. **Kiểm thử End-to-End trên Web Kiosk:** Khởi động `KioskServerMain`, mở trình duyệt và kiểm chứng trọn vẹn kịch bản demo từ phát hành thẻ → dùng Kiosk → khóa PIN → mở khóa PUK → đổi PIN → thuê/đổi pin/trả xe → xem log.

---

## 8. Những phần để lại cho bước Lập kế hoạch & Triển khai (Left to Builder)

- Cách chia nhỏ các file nguồn nội bộ bên trong `kiosk/src` và `applet/src` miễn giữ đúng ranh giới module và gói APDU đã đặc tả.
- Chi tiết bố cục CSS, màu sắc, biểu tượng SVG nội tuyến (offline) của Web Kiosk miễn rõ ràng, đẹp mắt và hiển thị đầy đủ các màn hình mục 6.1.
- Danh sách dữ liệu mẫu khởi tạo sẵn trong `data/station-store.json` (ví dụ 5 xe điện mẫu và 6 cục pin mẫu ở tủ đổi pin).
- Tiện ích tự tạo ảnh chân dung mẫu (hoặc file mẫu sẵn trong repo) phục vụ nút "Phát hành nhanh thẻ mẫu".
