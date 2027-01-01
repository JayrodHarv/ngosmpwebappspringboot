package com.jayrodharv.ngosmpwebappspringboot.dto.post;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public record PostView(long id, String title, String body, String type, String author,
                       Long avatarId, long commentCount, long likeCount, long revision, LocalDateTime publishedAt, LocalDateTime updatedAt,
                       int ownerId, List<PostTag> labels, Integer x, Integer y, Integer z, LocalDate dateBuilt,
                       Long worldId, String worldTitle, String worldColor, LocalDateTime eventDate, String color, boolean systemAuthor) {
    public String worldStyle() {
        return PostTag.pillStyle(worldColor);
    }

    public PostForm form(List<PostForm.Period> periods) {
        String tags = String.join(",", labels.stream().map(PostTag::name).toList());
        return new PostForm(title, body, tags, x, y, z, dateBuilt,worldId,eventDate,color,periods,null);
    }
}
