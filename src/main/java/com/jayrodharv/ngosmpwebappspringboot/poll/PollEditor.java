package com.jayrodharv.ngosmpwebappspringboot.poll;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Runs inside the optimistic post write. A rejected ballot rolls back publication too. */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class PollEditor {
    private final JdbcTemplate jdbc;

    public void create(long post) {
        jdbc.update("INSERT INTO vote(vote_id) VALUES (?)", post);
    }

    public boolean save(long post, int owner, long revision, PollDraft draft, boolean publish) {
        if (jdbc.queryForList("""
                SELECT post_id FROM post WHERE post_id=? AND created_by=? AND status='DRAFT' AND revision=? FOR UPDATE
                """, Long.class, post, owner, revision).isEmpty()) return false;
        var options = draft.validated(publish, LocalDateTime.now(ZoneOffset.UTC));
        var available = new HashSet<>(jdbc.queryForList("""
                SELECT pf.file_id FROM post_file pf JOIN image i ON i.image_id=pf.file_id
                WHERE pf.post_id=? FOR UPDATE
                """, Long.class, post));
        for (var choice : options) {
            if (!available.containsAll(choice.images())) throw new PollDraft.Invalid("Choose images from this post's media.");
        }
        jdbc.update("UPDATE vote SET start_at=?,end_at=?,max_selections=? WHERE vote_id=?",
                PollDraft.time(draft.startAt()), PollDraft.time(draft.endAt()), draft.maxSelections(), post);
        // No ballots exist until publication. Replacing draft rows also supports swapping names.
        jdbc.update("DELETE FROM vote_option WHERE vote_id=?", post);
        int position = 0;
        for (var choice : options) {
            long option;
            try {
                option = jdbc.queryForObject("""
                        INSERT INTO vote_option(vote_id,title,description,sort_order,created_by)
                        VALUES (?,?,?,?,?) RETURNING option_id
                        """, Long.class, post, choice.title(), choice.description(), position++, owner);
            } catch (DuplicateKeyException ex) {
                throw new PollDraft.Invalid("Each option needs a different name.");
            }
            int order = 0;
            for (long image : choice.images()) {
                jdbc.update("INSERT INTO vote_option_file(option_id,file_id,sort_order) VALUES (?,?,?)", option, image, order++);
            }
        }
        return true;
    }
}
