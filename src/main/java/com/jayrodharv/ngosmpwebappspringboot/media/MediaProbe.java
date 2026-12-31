package com.jayrodharv.ngosmpwebappspringboot.media;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Derive the served type from the container and visual stream, not the supplied filename. */
record MediaProbe(String mime, String extension, int width, int height, int seconds) {
    boolean video() {
        return mime.startsWith("video/");
    }

    static MediaProbe inspect(Path path) throws IOException {
        Process probe = new ProcessBuilder("ffprobe", "-v", "error", "-protocol_whitelist", "file",
                "-format_whitelist", "png_pipe,jpeg_pipe,webp_pipe,mov,matroska",
                "-select_streams", "V:0", "-show_entries",
                "stream=width,height,codec_name:format=format_name,duration:format_tags=major_brand",
                "-of", "default=nw=1", path.toString())
                .redirectError(ProcessBuilder.Redirect.DISCARD).start();
        try {
            if (!probe.waitFor(12, TimeUnit.SECONDS) || probe.exitValue() != 0) throw unsupported();
            Properties info = new Properties();
            try (var output = probe.getInputStream()) {
                info.load(new StringReader(new String(output.readNBytes(2048), StandardCharsets.UTF_8)));
            }
            int width = Integer.parseInt(info.getProperty("width"));
            int height = Integer.parseInt(info.getProperty("height"));
            if (width <= 0 || height <= 0 || (long) width * height > 80_000_000) throw unsupported();
            String format = info.getProperty("format_name", "");
            String codec = info.getProperty("codec_name", "");
            return switch (format) {
                case "png_pipe" -> new MediaProbe("image/png", "png", width, height, 0);
                case "jpeg_pipe" -> new MediaProbe("image/jpeg", "jpg", width, height, 0);
                case "webp_pipe" -> new MediaProbe("image/webp", "webp", width, height, 0);
                case "mov,mp4,m4a,3gp,3g2,mj2" -> {
                    boolean mov = info.getProperty("TAG:major_brand", "").strip().equals("qt");
                    yield new MediaProbe(mov ? "video/quicktime" : "video/mp4", mov ? "mov" : "mp4",
                            width, height, duration(info));
                }
                case "matroska,webm" -> {
                    if (!codec.matches("vp8|vp9|av1")) throw unsupported();
                    yield new MediaProbe("video/webm", "webm", width, height, duration(info));
                }
                default -> throw unsupported();
            };
        } catch (IllegalArgumentException invalid) {
            throw unsupported();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Media inspection interrupted", interrupted);
        } finally {
            if (probe.isAlive()) probe.destroyForcibly();
        }
    }

    private static int duration(Properties info) {
        String duration = info.getProperty("duration", "N/A");
        return duration.equals("N/A") ? 0 : (int) Math.ceil(Double.parseDouble(duration));
    }

    private static ResponseStatusException unsupported() {
        return new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
    }
}
