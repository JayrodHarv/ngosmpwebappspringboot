package com.jayrodharv.ngosmpwebappspringboot.dto.post;

import java.time.LocalDate;
import java.time.LocalDateTime;
import org.springframework.format.annotation.DateTimeFormat;
import java.util.Arrays;
import java.util.List;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record PostForm(@Size(max = 255) String title, @Size(max = 50000) String body,
                       @Pattern(regexp = "[^,]{0,50}(,[^,]{0,50}){0,9}",
                                message = "Use up to 10 tags, each at most 50 characters.") String tags,
                       Integer x, Integer y, Integer z, LocalDate dateBuilt,
                       Long worldId, @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime eventDate,
                       @Pattern(regexp = "#[0-9a-fA-F]{6}") String color, @Size(max=100) List<Period> periods,
                       @Pattern(regexp = "(?:#[0-9a-fA-F]{6})?(?:,(?:#[0-9a-fA-F]{6})?){0,9}") String tagColors) {
    public record Period(LocalDate start, LocalDate end, Boolean estimatedStart, Boolean estimatedEnd) {
        public Period {
            estimatedStart = Boolean.TRUE.equals(estimatedStart);
            estimatedEnd = Boolean.TRUE.equals(estimatedEnd);
        }
    }

    public PostForm(String title, String body, String tags, Integer x, Integer y, Integer z, LocalDate dateBuilt) {
        this(title, body, tags, x, y, z, dateBuilt, null, null, null, null, null);
    }

    public PostForm {
        title = title == null ? "" : title.strip();
        body = body == null ? "" : body.strip();
        tags = tags == null ? "" : tags.strip();
        color = color == null || color.isBlank() ? null : color.toLowerCase(java.util.Locale.ROOT);
        periods = periods == null || periods.isEmpty() ? List.of(new Period(null,null,false,false)) : periods;
    }

    public String timelineError(String type, boolean publishing) {
        if (!type.equals("world")) return null;
        var starts = new java.util.HashSet<LocalDate>();
        for (var period : periods) {
            if (period == null || period.start() == null) {
                if (publishing || period == null || period.end() != null || periods.size()>1) return "Enter a start date for each play period.";
                continue;
            }
            if (!starts.add(period.start())) return "Each visit needs a different start date.";
            if (period.end()!=null && period.end().isBefore(period.start())) return "End dates must be on or after the start date.";
            if (period.start().getYear()<1000 || period.start().getYear()>9999 ||
                    period.end()!=null && (period.end().getYear()>9999 || period.end().getYear()-period.start().getYear()>100))
                return "Use four-digit years and periods of at most 100 years.";
        }
        return null;
    }

    public List<String> labels() {
        return Arrays.stream(tags.split(",")).map(String::strip).filter(t -> !t.isBlank()).distinct().toList();
    }
}
