package com.xanhsm.config.migration;

import com.xanhsm.service.PiiCryptoService;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

/**
 * R2-3 (bước 2/3): mã hóa CCCD + ngày sinh của các khách hàng đã có (dữ liệu seed V2/V3 hoặc CSDL đang chạy)
 * sang id_number_enc / dob_enc và tính id_number_hmac. Là Spring bean nên Spring Boot tự đăng ký vào Flyway
 * và dùng chung PII_KEY_SECRET / PII_INDEX_SECRET với ứng dụng. Chỉ dùng JDBC chuẩn (H2 + PostgreSQL).
 * Dòng đã có id_number_enc được bỏ qua (chạy lại an toàn).
 */
@Component
public class V15__EncryptCustomerPii extends BaseJavaMigration {

    private final PiiCryptoService pii;

    public V15__EncryptCustomerPii(PiiCryptoService pii) {
        this.pii = pii;
    }

    @Override
    public void migrate(Context context) throws Exception {
        Connection conn = context.getConnection();
        record Row(long id, String idNumber, String dob) { }
        List<Row> rows = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT id, id_number, dob FROM customers WHERE id_number_enc IS NULL");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                rows.add(new Row(rs.getLong(1), rs.getString(2), rs.getString(3)));
            }
        }
        try (PreparedStatement up = conn.prepareStatement(
                "UPDATE customers SET id_number_enc = ?, dob_enc = ?, id_number_hmac = ? WHERE id = ?")) {
            for (Row r : rows) {
                String idNumber = r.idNumber() == null ? "" : r.idNumber().trim();
                String dob = r.dob() == null ? "" : r.dob().trim();
                up.setString(1, pii.encrypt(PiiCryptoService.CTX_ID_NUMBER, idNumber));
                up.setString(2, pii.encrypt(PiiCryptoService.CTX_DOB, dob));
                up.setString(3, pii.blindIndex(idNumber.isEmpty() ? "EMPTY-" + r.id() : idNumber));
                up.setLong(4, r.id());
                up.addBatch();
            }
            if (!rows.isEmpty()) {
                up.executeBatch();
            }
        }
    }
}
