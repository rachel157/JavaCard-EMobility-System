package com.xanhsm.entity;

import com.xanhsm.service.PiiCryptoService;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/** R2-3: CCCD bản rõ (entity) ⇄ AES-256-GCM (CSDL). Hibernate lấy instance qua Spring (SpringBeanContainer). */
@Converter
public class PiiIdNumberConverter implements AttributeConverter<String, String> {

    private final PiiCryptoService pii;

    public PiiIdNumberConverter(PiiCryptoService pii) {
        this.pii = pii;
    }

    @Override
    public String convertToDatabaseColumn(String attribute) {
        return pii.encrypt(PiiCryptoService.CTX_ID_NUMBER, attribute);
    }

    @Override
    public String convertToEntityAttribute(String dbData) {
        return pii.decrypt(PiiCryptoService.CTX_ID_NUMBER, dbData);
    }
}
