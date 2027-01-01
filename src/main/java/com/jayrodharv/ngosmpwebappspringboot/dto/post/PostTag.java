package com.jayrodharv.ngosmpwebappspringboot.dto.post;

import java.util.Arrays;
import java.util.List;

public record PostTag(long id, String name, String color) {
    public static List<PostTag> parse(String tags) {
        if (tags == null || tags.isEmpty()) return List.of();
        return Arrays.stream(tags.split(", ")).map(pair -> {
            String[] fields = pair.split(":",3);
            return new PostTag(Long.parseLong(fields[0]), fields[2], fields[1]);
        }).toList();
    }

    public String style() {
        return pillStyle(color);
    }

    // Pick the higher WCAG contrast ratio for both tag and world swatches.
    public static String pillStyle(String hex) {
        if (hex == null || !hex.matches("#[0-9a-fA-F]{6}")) return null;
        double luminance = .2126 * channel(hex, 1) + .7152 * channel(hex, 3) + .0722 * channel(hex, 5);
        return "--pill:" + hex + ";--pill-ink:" + (luminance > .179 ? "#000" : "#fff");
    }

    private static double channel(String hex, int index) {
        double value = Integer.parseInt(hex.substring(index, index + 2), 16) / 255.0;
        return value <= .04045 ? value / 12.92 : Math.pow((value + .055) / 1.055, 2.4);
    }
}
