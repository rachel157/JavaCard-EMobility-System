package com.xanhsm.entity;

import com.xanhsm.service.PiiCryptoService;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/** R2-3: Ngày sinh bản rõ (entity) ⇄ AES-256-GCM (CSDL). Hibernate lấy instance qua Spring (SpringBeanContainer). */
@Converter
public class PiiDobConverter implements AttributeConverter<String, String> {

    private final PiiCryptoService pii;

    public PiiDobConverter(PiiCryptoService pii) {
        this.pii = pii;
    }

    @Override
    public String convertToDatabaseColumn(String attribute) {
        return pii.encrypt(PiiCryptoService.CTX_DOB, attribute);
    }

    @Override
    public String convertToEntityAttribute(String dbData) {
        return pii.decrypt(PiiCryptoService.CTX_DOB, dbData);
    }
}
