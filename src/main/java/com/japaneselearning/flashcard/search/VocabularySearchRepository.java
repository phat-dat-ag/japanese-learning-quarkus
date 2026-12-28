package com.japaneselearning.flashcard.search;

import io.smallrye.mutiny.Uni;
import io.vertx.mutiny.sqlclient.Row;
import io.vertx.mutiny.sqlclient.RowSet;
import io.vertx.mutiny.sqlclient.SqlConnection;
import io.vertx.mutiny.sqlclient.Tuple;

import jakarta.enterprise.context.ApplicationScoped;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@ApplicationScoped
public class VocabularySearchRepository {
    private static final String CURRICULUM = """
            from vocabulary v
            where exists (select 1 from vocabulary_levels vl
                          join jlpt_levels j on j.id = vl.level_id
                          where vl.vocabulary_id = v.id %s)
              and exists (select 1 from lesson_vocabulary a
                          join lessons l on l.id = a.lesson_id
                          where a.vocabulary_id = v.id %s)
            """;

    public record Query(String sql, List<Object> parameters) {
    }

    // The generated pattern contains only quoted literals and fixed kana alternatives.
    private String rank(String column, String pattern, List<Object> parameters) {
        if (pattern == null) {
            return "0";
        }

        parameters.add("^" + pattern + "\\z");
        parameters.add("^" + pattern);
        parameters.add(pattern);

        return """
                case when regexp_like(%1$s collate utf8mb4_bin, ?, 'c') then 0
                     when regexp_like(%1$s collate utf8mb4_bin, ?, 'c') then 1
                     when regexp_like(%1$s collate utf8mb4_bin, ?, 'c') then 2
                     else 3 end
                """.formatted(column);
    }

    public Query matches(VocabularySearchCriteria criteria, String pattern) {
        List<Object> parameters = new ArrayList<>();
        String score = "0";

        if (pattern != null) {
            score = """
                    least(%s, coalesce((
                        select min(%s) from vocabulary_readings r
                        where r.vocabulary_id = v.id
                    ), 3))
                    """.formatted(
                    rank("v.word", pattern, parameters),
                    rank("r.reading", pattern, parameters)
            );
        }

        String level = "";
        String lesson = "";

        if (criteria.level() != null) {
            level = "and j.code = ?";
            parameters.add(criteria.level());
        }

        if (criteria.lessonId() != null) {
            lesson = "and l.id = ?";
            parameters.add(criteria.lessonId());
        }

        String sql = "select v.id, v.word, " + score + " as relevance "
                + CURRICULUM.formatted(level, lesson);

        return new Query(" from (" + sql + ") hits where relevance < 3", parameters);
    }

    public Uni<RowSet<Row>> page(
            SqlConnection connection,
            Query matches,
            VocabularySearchCriteria criteria
    ) {
        String sql = "select *" + matches.sql()
                + " order by relevance, id limit ? offset ?";

        Tuple args = Tuple.from(new ArrayList<>(matches.parameters()));

        args.addInteger(criteria.size());
        args.addInteger(criteria.page() * criteria.size());

        return connection.preparedQuery(sql).execute(args);
    }

    public Uni<Long> count(SqlConnection connection, Query matches) {
        return connection.preparedQuery("select count(*)" + matches.sql())
                .execute(Tuple.from(matches.parameters()))
                .map(rows -> rows.iterator().next().getLong(0));
    }

    public Uni<RowSet<Row>> metadata(
            SqlConnection connection,
            List<Long> ids,
            String pattern
    ) {
        List<Object> args = new ArrayList<>();
        String readingRank = rank("r.reading", pattern, args);
        String slots = String.join(",", Collections.nCopies(ids.size(), "?"));
        // Independent branches avoid multiplying readings by lessons and meanings.
        String sql = """
                select r.vocabulary_id, 'reading' kind, r.reading label, null code,
                       r.is_primary preferred, r.display_order seq, r.id ref,
                       %s score, null number_value
                from vocabulary_readings r where r.vocabulary_id in (%s)
                union all
                select vocabulary_id, 'meaning', meaning, null, is_primary,
                       display_order, id, 3, null
                from vocabulary_meanings where language_code = 'vi' and vocabulary_id in (%s)
                union all
                select a.vocabulary_id, 'part', p.name_vi, p.code, 0, 0, p.id, 3, null
                from vocabulary_parts_of_speech a join parts_of_speech p
                  on p.id = a.part_of_speech_id where a.vocabulary_id in (%s)
                union all
                select a.vocabulary_id, 'level', j.name, j.code, 0, j.display_order,
                       j.id, 3, null
                from vocabulary_levels a join jlpt_levels j on j.id = a.level_id
                where a.vocabulary_id in (%s)
                union all
                select a.vocabulary_id, 'lesson', l.title, j.code, -j.display_order,
                       l.display_order, l.id, 3, l.lesson_number
                from lesson_vocabulary a join lessons l on l.id = a.lesson_id
                join jlpt_levels j on j.id = l.level_id where a.vocabulary_id in (%s)
                order by preferred desc, seq, ref
                """.formatted(readingRank, slots, slots, slots, slots, slots);

        for (int branch = 0; branch < 5; branch++) {
            args.addAll(ids);
        }

        return connection.preparedQuery(sql).execute(Tuple.from(args));
    }
}
