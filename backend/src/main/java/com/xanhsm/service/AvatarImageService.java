package com.xanhsm.service;

import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;

@Service
public class AvatarImageService {

    public static final int MAX_UPLOAD_BYTES = 5 * 1024 * 1024;
    public static final int MAX_CHIP_AVATAR_BYTES = 8192;
    public static final int TARGET_SIZE = 128;
    public static final int CLOUD_TARGET_SIZE = 512;

    private static final float CLOUD_JPEG_QUALITY = 0.85f;
    private static final float[] QUALITY_STEPS = { 0.82f, 0.72f, 0.62f, 0.50f, 0.38f, 0.25f };
    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of(
            "image/jpeg",
            "image/jpg",
            "image/png",
            "image/webp"
    );

    public record ProcessedAvatar(byte[] chipBytes, byte[] cloudBytes) {
    }

    public BufferedImage validateAndDecode(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng chọn file ảnh đại diện.");
        }
        if (file.getSize() > MAX_UPLOAD_BYTES) {
            throw new IllegalArgumentException("Ảnh đại diện vượt quá dung lượng tối đa 5 MB.");
        }

        String contentType = normalizeContentType(file.getContentType());
        if (!ALLOWED_CONTENT_TYPES.contains(contentType)) {
            throw new IllegalArgumentException("Chỉ hỗ trợ ảnh JPG, PNG hoặc WebP (tối đa 5 MB).");
        }

        BufferedImage source;
        try (InputStream in = file.getInputStream()) {
            source = ImageIO.read(in);
        } catch (IOException ex) {
            throw new IllegalArgumentException("File tải lên không phải là ảnh hợp lệ.");
        }
        if (source == null || source.getWidth() <= 0 || source.getHeight() <= 0) {
            throw new IllegalArgumentException("File tải lên không phải là ảnh hợp lệ.");
        }
        return source;
    }

    public byte[] compressForChip(MultipartFile file) {
        return compressForChip(validateAndDecode(file));
    }

    public byte[] compressForChip(BufferedImage source) {
        BufferedImage squareScaled = cropAndScaleToSquare(source, TARGET_SIZE);

        for (float quality : QUALITY_STEPS) {
            byte[] encoded = encodeJpeg(squareScaled, quality);
            if (encoded.length <= MAX_CHIP_AVATAR_BYTES) {
                return encoded;
            }
        }

        throw new IllegalArgumentException("Ảnh quá phức tạp, vui lòng chọn ảnh đơn giản hơn.");
    }

    public byte[] compressForCloud(MultipartFile file) {
        return compressForCloud(validateAndDecode(file));
    }

    public byte[] compressForCloud(BufferedImage source) {
        BufferedImage squareScaled = cropAndScaleToSquare(source, CLOUD_TARGET_SIZE);
        return encodeJpeg(squareScaled, CLOUD_JPEG_QUALITY);
    }

    public ProcessedAvatar processForChipAndCloud(MultipartFile file) {
        BufferedImage source = validateAndDecode(file);
        return new ProcessedAvatar(compressForChip(source), compressForCloud(source));
    }

    private static String normalizeContentType(String contentType) {
        if (contentType == null) {
            return "";
        }
        String trimmed = contentType.trim().toLowerCase(Locale.ROOT);
        int semicolon = trimmed.indexOf(';');
        return semicolon >= 0 ? trimmed.substring(0, semicolon).trim() : trimmed;
    }

    private static BufferedImage cropAndScaleToSquare(BufferedImage src, int targetSize) {
        int width = src.getWidth();
        int height = src.getHeight();
        int side = Math.min(width, height);
        int x = (width - side) / 2;
        int y = (height - side) / 2;
        BufferedImage cropped = src.getSubimage(x, y, side, side);

        BufferedImage out = new BufferedImage(targetSize, targetSize, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2d = out.createGraphics();
        try {
            g2d.setColor(Color.WHITE);
            g2d.fillRect(0, 0, targetSize, targetSize);
            g2d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g2d.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2d.drawImage(cropped, 0, 0, targetSize, targetSize, null);
        } finally {
            g2d.dispose();
        }
        return out;
    }

    private static byte[] encodeJpeg(BufferedImage image, float quality) {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (!writers.hasNext()) {
            throw new IllegalStateException("Hệ thống không hỗ trợ xử lý ảnh đại diện.");
        }
        ImageWriter writer = writers.next();
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             MemoryCacheImageOutputStream ios = new MemoryCacheImageOutputStream(baos)) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(quality);
            }
            writer.setOutput(ios);
            writer.write(null, new IIOImage(image, null, null), param);
            ios.flush();
            return baos.toByteArray();
        } catch (IOException ex) {
            throw new IllegalArgumentException("File tải lên không phải là ảnh hợp lệ.");
        } finally {
            writer.dispose();
        }
    }
}
