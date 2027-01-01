package com.jayrodharv.ngosmpwebappspringboot.dto.post;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public record PostView(long id, String title, String body, String type, String author,
                       Long avatarId, long commentCount, long likeCount, long revision, LocalDateTime publishedAt, LocalDateTime updatedAt,
                       int ownerId, String tags, Integer x, Integer y, Integer z, LocalDate dateBuilt) {
    public List<String> labels() {
        return tags == null ? List.of() : List.of(tags.split(", "));
    }

    public PostForm form() {
        return new PostForm(title, body, tags, x, y, z, dateBuilt);
    }
}
