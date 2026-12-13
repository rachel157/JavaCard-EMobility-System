package com.xanhsm.common;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public class FieldValidationException extends RuntimeException {

    private static final String DEFAULT_MESSAGE = "Vui lòng kiểm tra lại thông tin đã nhập.";

    private final Map<String, String> fieldErrors;

    public FieldValidationException(String message, Map<String, String> fieldErrors) {
        super(message != null ? message : DEFAULT_MESSAGE);
        this.fieldErrors = fieldErrors == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(fieldErrors));
    }

    public FieldValidationException(Map<String, String> fieldErrors) {
        this(DEFAULT_MESSAGE, fieldErrors);
    }

    public FieldValidationException(String field, String fieldError) {
        this(fieldError, Collections.singletonMap(field, fieldError));
    }

    public Map<String, String> getFieldErrors() {
        return fieldErrors;
    }
}
