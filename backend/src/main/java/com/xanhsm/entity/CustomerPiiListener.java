package com.xanhsm.entity;

import com.xanhsm.service.PiiCryptoService;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;

/** R2-3: tính chỉ mục mù id_number_hmac trước khi INSERT/UPDATE khách hàng (instance do Spring tạo). */
public class CustomerPiiListener {

    private final PiiCryptoService pii;

    public CustomerPiiListener(PiiCryptoService pii) {
        this.pii = pii;
    }

    @PrePersist
    @PreUpdate
    public void computeBlindIndex(Customer customer) {
        customer.setIdNumberHmac(pii.blindIndex(customer.getIdNumber()));
    }
}
