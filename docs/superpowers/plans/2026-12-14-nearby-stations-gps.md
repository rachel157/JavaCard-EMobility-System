# Kế hoạch Triển khai: Tra cứu Trạm Xe Điện Gần Bạn (GPS + Quản lý Trạm)

**Mục tiêu:** Nâng cấp tính năng **Trạm xe** trên App Khách Hàng (`/app`) từ danh sách tĩnh 1 trạm thành **Tra cứu trạm xe điện gần bạn theo GPS thực tế** (tính khoảng cách Haversine, sắp xếp gần nhất, lọc trạm còn xe, chỉ đường Google Maps), đồng thời bổ sung **Quản lý trạm xe** trên Cổng Quản Trị (`/admin`) và thêm dữ liệu nhiều trạm thực tế qua Flyway `V3`.

**Kiến trúc:**
- **Database (Flyway `V3`):** Thêm 4 trạm Hà Nội có tọa độ thật + 6 xe điện mới (`ON CONFLICT DO NOTHING` an toàn cho Render PostgreSQL đang chạy).
- **Backend (Spring Boot 3):** Nâng cấp `GET /api/customer/stations?lat=&lng=` tính khoảng cách Haversine và sắp xếp gần nhất; bổ sung `POST/PUT /api/admin/stations` cho `ADMIN`.
- **Frontend (Next.js):** Nâng cấp `StationsTab.tsx` với định vị GPS trình duyệt, tìm kiếm/lọc trạm còn xe, badge khoảng cách & nút **Chỉ đường** Google Maps; thêm `StationManagementPanel.tsx` trên `/admin`.

---

### Task 1: Flyway `V3` — Thêm 4 trạm Hà Nội & 6 xe điện thực tế
- **Create:** `backend/src/main/resources/db/migration/V3__seed_more_stations.sql`
- Thêm 4 trạm (`ST-HN-02` Hoàn Kiếm, `ST-HN-03` Mỹ Đình, `ST-HN-04` Đống Đa, `ST-HN-05` Hồ Tây) kèm `latitude`/`longitude` thực tế và 6 xe điện (`EV-HN-005`..`EV-HN-010`) dùng `ON CONFLICT DO NOTHING`.
- **Verify:** `SchemaMigrationTest` xác nhận tổng 5 trạm và 10 xe điện.

### Task 2: Backend — Tính khoảng cách Haversine (`GET /api/customer/stations`) & CRUD Trạm (`ADMIN`)
- **Create:** `backend/src/main/java/com/xanhsm/dto/UpsertStationRequest.java`
- **Modify:**
  - `backend/src/main/java/com/xanhsm/service/CustomerAppService.java`: thêm `listStationsWithVehicles(Double lat, Double lng)` tính `distanceKm` (Haversine, làm tròn 1 chữ số thập phân) và sắp xếp tăng dần theo khoảng cách khi có `lat`/`lng` hợp lệ.
  - `backend/src/main/java/com/xanhsm/controller/CustomerAppController.java`: nhận `@RequestParam(required = false) Double lat, Double lng`.
  - `backend/src/main/java/com/xanhsm/service/AdminService.java` & `AdminController.java`: thêm `POST /api/admin/stations` và `PUT /api/admin/stations/{id}` (validate mã trạm, tên, địa chỉ, tọa độ `-90..90` / `-180..180`, trạng thái `ACTIVE`/`INACTIVE`, ghi `CardAuditLog`).
- **Tests:** Bổ sung test Haversine sort vào `CustomerAppIntegrationTest` và test CRUD trạm + chặn `STAFF` (`403`) vào `StaffAdminIntegrationTest`.
- **Verify:** `$env:JAVA_HOME="C:\Program Files\Java\jdk-17"; mvn -f backend/pom.xml test` PASS.

### Task 3: Frontend App Khách Hàng (`/app`) — GPS, Khoảng cách, Lọc & Chỉ đường
- **Modify:**
  - `frontend/src/types/kiosk.ts`: thêm `distanceKm?: number | null` vào `CustomerStationWithVehicles`.
  - `frontend/src/app/app/page.tsx`: hỗ trợ truyền `lat`/`lng` khi tải `/api/customer/stations`.
  - `frontend/src/components/mobile/StationsTab.tsx`:
    - Nút **Định vị gần tôi** (gọi `navigator.geolocation.getCurrentPosition`, xử lý thân thiện khi người dùng từ chối quyền GPS).
    - Ô tìm kiếm nhanh theo tên/địa chỉ trạm + nút lọc **Chỉ trạm còn xe**.
    - Hiển thị badge **Cách X,X km** và nhãn **Gần nhất** cho trạm đầu tiên khi đã định vị.
    - Nút **Chỉ đường** mở Google Maps (`https://www.google.com/maps/dir/?api=1&destination=<lat>,<lng>`).

### Task 4: Frontend Quản Trị (`/admin`) — Tab Quản lý Trạm & Auto-Deploy
- **Create:** `frontend/src/components/admin/StationManagementPanel.tsx` (thêm trạm mới, chỉnh sửa địa chỉ/tọa độ, bật/tắt trạng thái `ACTIVE`/`INACTIVE` kèm validate đầy đủ).
- **Modify:** `frontend/src/app/admin/page.tsx`: thêm tab **Quản lý trạm**.
- **Verify & Deploy:**
  - `mvn -f backend/pom.xml test` (JDK 17)
  - `npm --prefix frontend test`
  - `npm --prefix frontend run build`
  - Commit & `git push origin feat/xanh-sm-fullstack` để Render + Vercel tự động cập nhật bản mới.
