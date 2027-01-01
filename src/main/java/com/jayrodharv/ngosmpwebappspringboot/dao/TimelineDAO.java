package com.jayrodharv.ngosmpwebappspringboot.dao;

import com.jayrodharv.ngosmpwebappspringboot.dto.post.PostForm.Period;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class TimelineDAO {
    private final JdbcTemplate jdbc;

    public record Choice(long id, String title) {}
    public record Entry(long id, long worldId, String title, String type, String author, LocalDate date, Long image) {}
    public record World(long id, String title, String color, List<Period> periods, List<Entry> entries) {}

    public List<Choice> choices() {
        return jdbc.query("""
                SELECT p.post_id,p.title FROM post p JOIN post_type t USING(post_type_id)
                WHERE t.slug='world' AND p.status='PUBLISHED' ORDER BY p.title,p.post_id
                """, (rs,i)->new Choice(rs.getLong(1),rs.getString(2)));
    }

    public List<Period> periods(long id) {
        return jdbc.query("SELECT * FROM world_period WHERE world_id=? ORDER BY start_date",
                (rs,i)->period(rs),id);
    }

    private Period period(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Period(rs.getObject("start_date", LocalDate.class),rs.getObject("end_date",LocalDate.class),
                rs.getBoolean("estimated_start"),rs.getBoolean("estimated_end"));
    }

    public List<Entry> entries(Long world, boolean votes) {
        return jdbc.query("""
                SELECT p.post_id,p.world_id,p.title,t.slug,u.display_name,
                       COALESCE(b.date_built,p.event_date,DATE(p.published_at),DATE(p.created_at)) AS occurred,
                       (SELECT pf.file_id FROM post_file pf JOIN file f USING(file_id)
                        WHERE pf.post_id=p.post_id AND NOT f.blocked AND f.file_type='IMAGE'
                        ORDER BY pf.role='COVER' DESC,pf.sort_order,pf.file_id LIMIT 1) AS preview
                FROM post p JOIN post w ON w.post_id=p.world_id
                JOIN post_type t ON t.post_type_id=p.post_type_id
                JOIN user u ON u.user_id=p.created_by LEFT JOIN build b ON b.build_id=p.post_id
                WHERE p.status='PUBLISHED' AND w.status='PUBLISHED' AND (? IS NULL OR p.world_id=?)
                AND (? OR t.slug<>'vote') ORDER BY occurred,p.published_at,p.post_id
                """, (rs,i)->new Entry(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getString(4),
                        rs.getString(5),rs.getObject(6,LocalDate.class),rs.getObject(7,Long.class)),world,world,votes);
    }

    public List<World> history(boolean votes) {
        var worlds = new LinkedHashMap<Long,World>();
        jdbc.query("""
                SELECT p.post_id,p.title,c.hex,d.* FROM post p JOIN world_period d ON d.world_id=p.post_id
                JOIN post_color c ON c.world_id=p.post_id
                WHERE p.status='PUBLISHED' ORDER BY d.start_date,p.post_id
                """, (RowCallbackHandler) rs -> {
            long id = rs.getLong(1);
            if (!worlds.containsKey(id)) worlds.put(id,new World(id,rs.getString(2),rs.getString(3),new ArrayList<>(),new ArrayList<>()));
            worlds.get(id).periods().add(period(rs));
        });
        for (Entry item : entries(null,votes)) {
            World world = worlds.get(item.worldId());
            if (world!=null) world.entries().add(item);
        }
        return List.copyOf(worlds.values());
    }
}
