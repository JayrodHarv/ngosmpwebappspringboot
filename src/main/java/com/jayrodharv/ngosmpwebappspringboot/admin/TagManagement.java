package com.jayrodharv.ngosmpwebappspringboot.admin;

import com.jayrodharv.ngosmpwebappspringboot.dto.post.PostTag;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class TagManagement {
    private final JdbcTemplate jdbc;

    public record Item(PostTag tag, String description, long revision, int uses) {}

    public List<Item> list(String query) {
        return jdbc.query("""
                SELECT t.tag_id,t.name,c.hex,t.description,t.revision,COUNT(*) AS uses_count
                FROM tag t JOIN tag_type tt USING(tag_type_id)
                JOIN post_tag pt USING(tag_id) JOIN post p USING(post_id)
                LEFT JOIN post_color c ON c.tag_id=t.tag_id
                WHERE tt.name='Community' AND p.status='PUBLISHED' AND LOCATE(?,t.name)>0
                GROUP BY t.tag_id,t.name,c.hex,t.description,t.revision ORDER BY t.name
                """, (rs,i) -> new Item(new PostTag(rs.getLong(1),rs.getString(2),rs.getString(3)),
                rs.getString(4),rs.getLong(5),rs.getInt(6)),query);
    }

    static class InvalidEdit extends RuntimeException {
        InvalidEdit(String message) { super(message); }
    }

    @Transactional
    public void edit(int actor, long id, long revision, String name, String description, String color) {
        if (name.isBlank() || name.length()>50 || name.contains(",") || name.codePoints().anyMatch(Character::isISOControl))
            throw new InvalidEdit("Use a tag name of 1–50 characters without commas or control characters.");
        if (description.length()>255) throw new InvalidEdit("Use a description of up to 255 characters.");
        if (!color.matches("#[0-9a-fA-F]{6}")) throw new InvalidEdit("Choose a color from the palette.");
        int changed = jdbc.update("""
                UPDATE tag t JOIN tag_type tt USING(tag_type_id)
                SET t.name=?,t.description=?,t.updated_by=?,t.updated_at=CURRENT_TIMESTAMP,t.revision=t.revision+1
                WHERE t.tag_id=? AND t.revision=? AND tt.name='Community'
                AND EXISTS (SELECT 1 FROM post_tag pt JOIN post p USING(post_id)
                            WHERE pt.tag_id=t.tag_id AND p.status='PUBLISHED')
                """,name,description,actor,id,revision);
        if (changed!=1) throw new InvalidEdit("This tag changed or is no longer published. Review the latest version.");
        jdbc.update("UPDATE post_color SET tag_id=NULL WHERE tag_id=?",id);
        if (jdbc.update("UPDATE post_color SET tag_id=? WHERE hex=? AND tag_id IS NULL AND world_id IS NULL",id,color)!=1)
            throw new InvalidEdit("That color is unavailable. Choose another color.");
        jdbc.update("""
                INSERT INTO audit_log(table_name,action_type,record_id,changed_by,new_values)
                VALUES ('tag','UPDATE',?,?,JSON_OBJECT('event','Community tag edited','name',?,'color',?))
                """,id,actor,name,color);
    }
}
