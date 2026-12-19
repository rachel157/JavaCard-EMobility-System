package com.xanhsm;

import com.xanhsm.service.AvatarImageService;
import com.xanhsm.service.CloudflareR2AvatarStorageService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AvatarImageServiceTest {

    // Standard valid 1x1 lossless WebP image
    private static final byte[] MINIMAL_WEBP = Base64.getDecoder()
            .decode("UklGRh4AAABXRUJQVlA4TBEAAAAvAAAAAAfQ//73v/+BiOh/AAA=");

    private final AvatarImageService avatarImageService = new AvatarImageService();

    @Test
    void compressForCloudProduces512SquareJpeg() throws Exception {
        byte[] pngBytes = createTestPng(640, 400);
        MockMultipartFile file = new MockMultipartFile("file", "photo.png", "image/png", pngBytes);

        byte[] cloudBytes = avatarImageService.compressForCloud(file);

        assertThat(cloudBytes).isNotEmpty();
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(cloudBytes));
        assertThat(decoded).isNotNull();
        assertThat(decoded.getWidth()).isEqualTo(AvatarImageService.CLOUD_TARGET_SIZE);
        assertThat(decoded.getHeight()).isEqualTo(AvatarImageService.CLOUD_TARGET_SIZE);
    }

    @Test
    void processForChipAndCloudDecodesRealWebp() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "avatar.webp", "image/webp", MINIMAL_WEBP);

        AvatarImageService.ProcessedAvatar processed = avatarImageService.processForChipAndCloud(file);

        assertThat(processed.chipBytes()).isNotEmpty();
        assertThat(processed.chipBytes().length).isLessThanOrEqualTo(AvatarImageService.MAX_CHIP_AVATAR_BYTES);
        assertThat(processed.cloudBytes()).isNotEmpty();
        BufferedImage cloudDecoded = ImageIO.read(new ByteArrayInputStream(processed.cloudBytes()));
        assertThat(cloudDecoded).isNotNull();
        assertThat(cloudDecoded.getWidth()).isEqualTo(AvatarImageService.CLOUD_TARGET_SIZE);
        assertThat(cloudDecoded.getHeight()).isEqualTo(AvatarImageService.CLOUD_TARGET_SIZE);
    }

    @Test
    void rejectsFakeMimeAndOversizedFile() {
        MockMultipartFile fake = new MockMultipartFile(
                "file", "fake.jpg", "image/jpeg", "not-an-image".getBytes()
        );
        assertThatThrownBy(() -> avatarImageService.processForChipAndCloud(fake))
                .isInstanceOf(IllegalArgumentException.class);

        byte[] oversizedBytes = new byte[AvatarImageService.MAX_UPLOAD_BYTES + 1];
        MockMultipartFile oversized = new MockMultipartFile(
                "file", "big.png", "image/png", oversizedBytes
        );
        assertThatThrownBy(() -> avatarImageService.processForChipAndCloud(oversized))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void disabledR2StorageServiceReportsDisabledAndIgnoresDelete() {
        CloudflareR2AvatarStorageService service =
                new CloudflareR2AvatarStorageService(false, "", "", "", "", "");

        assertThat(service.isEnabled()).isFalse();
        service.deleteByUrl("https://pub-demo.r2.dev/avatars/staff/1/abc.jpg");
    }

    @Test
    void extractObjectKeyMatchesPublicUrlAndRejectsExternalUrls() {
        assertThat(CloudflareR2AvatarStorageService.extractObjectKey(
                "https://pub-demo.r2.dev/",
                "https://pub-demo.r2.dev/avatars/customers/5/uuid.jpg"
        )).isEqualTo("avatars/customers/5/uuid.jpg");

        assertThat(CloudflareR2AvatarStorageService.extractObjectKey(
                "https://pub-demo.r2.dev",
                "https://evil.example.com/avatars/customers/5/uuid.jpg"
        )).isNull();

        assertThat(CloudflareR2AvatarStorageService.extractObjectKey(
                "https://pub-demo.r2.dev",
                null
        )).isNull();
    }

    private static byte[] createTestPng(int width, int height) throws Exception {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(0, 181, 173));
        g.fillRect(0, 0, width, height);
        g.setColor(Color.WHITE);
        g.fillOval(width / 4, height / 4, width / 2, height / 2);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }
}
