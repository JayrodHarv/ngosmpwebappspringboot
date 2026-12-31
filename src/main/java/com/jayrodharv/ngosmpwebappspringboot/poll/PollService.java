package com.jayrodharv.ngosmpwebappspringboot.poll;

import com.jayrodharv.ngosmpwebappspringboot.config.CustomUserDetails;
import com.jayrodharv.ngosmpwebappspringboot.model.Permission;
import com.jayrodharv.ngosmpwebappspringboot.service.AuthorizationService;
import java.time.LocalDateTime;
import java.util.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class PollService {
    private final JdbcTemplate jdbc;
    private final AuthorizationService auth;
    private static final String PHASE = """
            CASE WHEN p.status='DRAFT' THEN 'drafts'
                 WHEN v.end_at <= UTC_TIMESTAMP() THEN 'concluded'
                 WHEN v.start_at > UTC_TIMESTAMP() THEN 'pending'
                 ELSE 'active' END
            """;

    public record Summary(long id, String title, String author, String phase, int options, long voters,
                          LocalDateTime start, LocalDateTime end) {}
    public record Page(List<Summary> items, int number, boolean more) {}
    public record Window(long id, int owner, int round, String phase, int limit,
                         LocalDateTime start, LocalDateTime end) {}
    public record Option(long id, String title, String description, List<Long> images, long count, boolean selected) {}
    public record Ballot(Window window, List<Option> options, long voters, boolean voted, boolean results) {}

    public Page list(String tab, int page, Integer user) {
        if (!Set.of("active", "pending", "concluded", "drafts").contains(tab)) throw new ResponseStatusException(BAD_REQUEST);
        int number = Math.max(page, 1);
        var rows = jdbc.query("""
                SELECT p.post_id, p.title, u.display_name, v.start_at, v.end_at, %s AS phase,
                    (SELECT COUNT(*) FROM vote_option o WHERE o.vote_id=v.vote_id) choices,
                    (SELECT COUNT(DISTINCT b.user_id) FROM user_vote b JOIN vote_option o USING(option_id)
                     WHERE o.vote_id=v.vote_id) voters
                FROM post p JOIN vote v ON v.vote_id=p.post_id JOIN user u ON u.user_id=p.created_by
                WHERE p.status='PUBLISHED' OR (p.status='DRAFT' AND p.created_by=?)
                HAVING phase=? ORDER BY p.post_id DESC LIMIT 21 OFFSET ?
                """.formatted(PHASE), (rs, n) -> new Summary(rs.getLong("post_id"), rs.getString("title"),
                rs.getString("display_name"), rs.getString("phase"), rs.getInt("choices"), rs.getLong("voters"),
                rs.getObject("start_at", LocalDateTime.class), rs.getObject("end_at", LocalDateTime.class)),
                user, tab, (number - 1L) * 20);
        return new Page(rows.stream().limit(20).toList(), number, rows.size() > 20);
    }

    private Window window(long id, Integer draftOwner, boolean lock) {
        String sql = """
                SELECT p.created_by, v.round_number, v.max_selections, v.start_at, v.end_at, %s AS phase
                FROM post p JOIN vote v ON v.vote_id=p.post_id WHERE p.post_id=? AND
                ((? IS NULL AND p.status='PUBLISHED') OR (p.status='DRAFT' AND p.created_by=?))
                """.formatted(PHASE);
        return jdbc.query(sql + (lock ? " FOR UPDATE" : ""), (rs, n) -> new Window(id, rs.getInt("created_by"),
                rs.getInt("round_number"), rs.getString("phase"), rs.getInt("max_selections"),
                rs.getObject("start_at", LocalDateTime.class), rs.getObject("end_at", LocalDateTime.class)),
                id, draftOwner, draftOwner).stream().findFirst().orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    private List<Option> options(long id, Integer viewer) {
        Map<Long,List<Long>> images = new HashMap<>();
        jdbc.query("""
                SELECT f.option_id,f.file_id FROM vote_option_file f JOIN vote_option o USING(option_id)
                JOIN post_file pf ON pf.post_id=o.vote_id AND pf.file_id=f.file_id
                JOIN file media ON media.file_id=f.file_id AND NOT media.blocked
                WHERE o.vote_id=? ORDER BY f.sort_order
                """, (RowCallbackHandler) rs -> {
            images.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(rs.getLong(2));
        }, id);
        return jdbc.query("""
                SELECT o.option_id,o.title,o.description,o.vote_count,b.user_id IS NOT NULL AS selected
                FROM vote_option o LEFT JOIN user_vote b ON b.option_id=o.option_id AND b.user_id=?
                WHERE o.vote_id=? ORDER BY o.sort_order,o.option_id
                """, (rs, n) -> new Option(rs.getLong(1), rs.getString(2), rs.getString(3),
                images.getOrDefault(rs.getLong(1), List.of()), rs.getLong(4), rs.getBoolean(5)), viewer, id);
    }

    @Transactional(readOnly = true)
    public PollDraft draft(long id, int owner) {
        var window = window(id, owner, false);
        var choices = options(id, owner).stream().map(o -> new PollDraft.Choice(o.title(), o.description(), o.images())).toList();
        return new PollDraft(Objects.toString(window.start(), ""), Objects.toString(window.end(), ""), window.limit(), choices);
    }

    @Transactional(readOnly = true)
    public Ballot ballot(long id, Integer viewer) {
        var window = window(id, null, false);
        var options = options(id, viewer);
        boolean voted = options.stream().anyMatch(Option::selected);
        long voters = jdbc.queryForObject("""
                SELECT COUNT(DISTINCT b.user_id) FROM user_vote b JOIN vote_option o USING(option_id) WHERE o.vote_id=?
                """, Long.class, id);
        return new Ballot(window, options, voters, voted, voted || window.phase().equals("concluded"));
    }

    private Window lockRound(long id, int round) {
        // Read the time after acquiring the lock: a queued request may have crossed the deadline.
        var locked = window(id, null, true);
        if (locked.round() != round) throw new ResponseStatusException(CONFLICT);
        return window(id, null, true);
    }

    @Transactional
    public void cast(long id, int round, int player, List<Long> selection, boolean retract) {
        var window = lockRound(id, round);
        if (!window.phase().equals("active")) throw new ResponseStatusException(CONFLICT);
        var choices = jdbc.queryForList("SELECT option_id FROM vote_option WHERE vote_id=?", Long.class, id);
        if (!retract && (selection.isEmpty() || selection.size() > window.limit()
                || new HashSet<>(selection).size() != selection.size() || !choices.containsAll(selection))) {
            throw new ResponseStatusException(BAD_REQUEST);
        }
        clear(choices, player);
        if (!retract) {
            for (long option : selection) jdbc.update("INSERT INTO user_vote(user_id,option_id) VALUES (?,?)", player, option);
        }
        log.info("Ballot changed postId={} round={} retract={}", id, round, retract);
    }

    // Delete by ID, not a join: the existing delete trigger writes vote_option.
    private void clear(List<Long> ids, Integer player) {
        if (ids.isEmpty()) return;
        String marks = String.join(",", Collections.nCopies(ids.size(), "?"));
        var args = new ArrayList<Object>(ids);
        String sql = "DELETE FROM user_vote WHERE option_id IN (" + marks + ")";
        if (player != null) {
            sql += " AND user_id=?";
            args.add(player);
        }
        jdbc.update(sql, args.toArray());
    }

    @Transactional
    public void manage(long id, int round, CustomUserDetails actor, boolean restart, boolean confirmed) {
        var window = lockRound(id, round);
        auth.requireOwnOrAll(actor, Permission.VOTE_EDIT_OWN, Permission.VOTE_EDIT_ALL, actor.getUserId() == window.owner());
        if (restart) {
            if (!confirmed) throw new ResponseStatusException(BAD_REQUEST);
            if (!window.phase().equals("concluded")) throw new ResponseStatusException(CONFLICT);
            clear(jdbc.queryForList("SELECT option_id FROM vote_option WHERE vote_id=?", Long.class, id), null);
            jdbc.update("UPDATE vote SET start_at=UTC_TIMESTAMP(), end_at=NULL, round_number=round_number+1 WHERE vote_id=?", id);
        } else {
            if (!window.phase().equals("active")) throw new ResponseStatusException(CONFLICT);
            jdbc.update("UPDATE vote SET end_at=UTC_TIMESTAMP() WHERE vote_id=?", id);
        }
        jdbc.update("""
                INSERT INTO audit_log(table_name,action_type,record_id,changed_by,new_values)
                VALUES ('vote','UPDATE',?,?,JSON_OBJECT('event',?,'round',?))
                """, id, actor.getUserId(), restart ? "Restarted vote" : "Closed vote", round);
        log.info("Vote managed postId={} round={} restart={} actorId={}", id, round, restart, actor.getUserId());
    }
}
