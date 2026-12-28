package com.xanhsm.support;

import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcBuilderCustomizer;
import org.springframework.stereotype.Component;
import org.springframework.test.web.servlet.setup.ConfigurableMockMvcBuilder;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Giả lập client hợp lệ (Next.js proxy) cho các test tích hợp: mọi request MockMvc tự động mang
 * header khóa thiết bị Kiosk (B1-1) và header chống CSRF (B1-5).
 * Test tấn công (SecurityHardeningIntegrationTest) dựng MockMvc riêng KHÔNG có các header này.
 */
@Component
public class DefaultClientHeadersCustomizer implements MockMvcBuilderCustomizer {

    public static final String TEST_KIOSK_KEY = "xanh-sm-test-kiosk-key-2026";

    @Override
    public void customize(ConfigurableMockMvcBuilder<?> builder) {
        builder.defaultRequest(get("/")
                .header("X-Kiosk-Key", TEST_KIOSK_KEY)
                .header("X-Requested-With", "XanhSM"));
    }
}
