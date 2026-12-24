package com.jayrodharv.ngosmpwebappspringboot.dto.post;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record PostForm(@Size(max = 255) String title, @Size(max = 50000) String body,
                       @Pattern(regexp = "[^,]{0,50}(,[^,]{0,50}){0,9}",
                                message = "Use up to 10 tags, each at most 50 characters.") String tags,
                       Integer x, Integer y, Integer z, LocalDate dateBuilt) {
    public PostForm {
        title = title == null ? "" : title.strip();
        body = body == null ? "" : body.strip();
        tags = tags == null ? "" : tags.strip();
    }

    public List<String> labels() {
        return Arrays.stream(tags.split(",")).map(String::strip).filter(t -> !t.isBlank()).distinct().toList();
    }
}
