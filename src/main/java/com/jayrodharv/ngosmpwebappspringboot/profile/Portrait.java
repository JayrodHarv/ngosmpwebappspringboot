package com.jayrodharv.ngosmpwebappspringboot.profile;

import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.springframework.web.multipart.MultipartFile;

/** Decode a bounded image and publish only a square PNG, never the original or its metadata. */
final class Portrait {
    private Portrait() {}

    static byte[] normalize(MultipartFile upload) throws IOException {
        if (upload.getSize() > 5 * 1024 * 1024) throw new IOException("Picture too large");
        try (var input = upload.getInputStream(); var stream = new MemoryCacheImageInputStream(input)) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new IOException("Unknown picture format");
            var reader = readers.next();
            try {
                String format = reader.getFormatName();
                if (!format.equalsIgnoreCase("png") && !format.equalsIgnoreCase("jpeg")) {
                    throw new IOException("Unsupported picture format");
                }
                reader.setInput(stream, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > 16_000_000) {
                    throw new IOException("Invalid dimensions");
                }
                int size = Math.min(width, height);
                var params = reader.getDefaultReadParam();
                params.setSourceRegion(new java.awt.Rectangle((width-size)/2, (height-size)/2, size, size));
                return resize(reader.read(0, params));
            } finally {
                reader.dispose();
            }
        }
    }

    private static byte[] resize(BufferedImage image) throws IOException {
        var square = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        var graphics = square.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, image.getWidth() < 256
                    ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR : RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.drawImage(image, 0, 0, 256, 256, null);
        } finally {
            graphics.dispose();
        }
        var bytes = new ByteArrayOutputStream();
        try (var output = new MemoryCacheImageOutputStream(bytes)) {
            ImageIO.write(square, "png", output);
        }
        return bytes.toByteArray();
    }
}
