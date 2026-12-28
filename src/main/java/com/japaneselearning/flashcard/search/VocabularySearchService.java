package com.japaneselearning.flashcard.search;

import com.japaneselearning.common.exception.ResourceNotFoundException;
import com.japaneselearning.flashcard.dto.FlashcardPageResponse;
import com.japaneselearning.flashcard.service.FlashcardValidation;

import io.smallrye.mutiny.Uni;
import io.vertx.mutiny.sqlclient.Pool;
import io.vertx.mutiny.sqlclient.Row;
import io.vertx.mutiny.sqlclient.RowSet;
import io.vertx.mutiny.sqlclient.SqlConnection;
import io.vertx.mutiny.sqlclient.Tuple;

import jakarta.enterprise.context.ApplicationScoped;

import java.util.LinkedHashMap;
import java.util.List;

@ApplicationScoped
public class VocabularySearchService {
    private final Pool pool;
    private final VocabularySearchRepository repository;

    public VocabularySearchService(Pool pool, VocabularySearchRepository repository) {
        this.pool = pool;
        this.repository = repository;
    }

    public Uni<FlashcardPageResponse<VocabularySearchItemResponse>> search(
            VocabularySearchCriteria criteria
    ) {
        String pattern = criteria.keyword() == null
                ? null : JapaneseSearchNormalizer.pattern(criteria.keyword());

        var matches = repository.matches(criteria, pattern);

        return pool.withTransaction(connection ->
                validateScope(connection, criteria)
                        .chain(() -> repository.page(connection, matches, criteria))
                        .chain(rows -> assemble(connection, criteria, pattern, rows))
                        .chain(items -> repository.count(connection, matches)
                                .map(total -> FlashcardPageResponse.of(
                                        items,
                                        criteria.page(),
                                        criteria.size(),
                                        total
                                ))
                        )
        );
    }

    private Uni<Void> validateScope(SqlConnection connection, VocabularySearchCriteria criteria) {
        if (criteria.level() == null && criteria.lessonId() == null) {
            return Uni.createFrom().voidItem();
        }

        String sql = """
                select (select code from jlpt_levels where code = ?) requested,
                       (select j.code from lessons l join jlpt_levels j on j.id = l.level_id
                        where l.id = ?) actual
                """;
        return connection.preparedQuery(sql)
                .execute(Tuple.of(criteria.level(), criteria.lessonId()))
                .invoke(rows -> {
                    Row row = rows.iterator().next();
                    String actual = row.getString("actual");

                    if (criteria.level() != null
                            && !criteria.level().equals(row.getString("requested"))
                    ) {
                        throw FlashcardValidation.invalid("level", "Unknown level");
                    }

                    if (criteria.lessonId() != null && actual == null) {
                        throw new ResourceNotFoundException("LESSON_NOT_FOUND", "Lesson not found");
                    }

                    if (actual != null
                            && criteria.level() != null
                            && !actual.equals(criteria.level())
                    ) {
                        throw FlashcardValidation.invalid(
                                "lessonId",
                                "Lesson must belong to the selected level"
                        );
                    }
                })
                .replaceWithVoid();
    }

    private Uni<List<VocabularySearchItemResponse>> assemble(
            SqlConnection connection,
            VocabularySearchCriteria criteria,
            String pattern,
            RowSet<Row> rows
    ) {
        var page = new LinkedHashMap<Long, VocabularySearchAssembler>();

        for (Row row : rows) {
            page.put(row.getLong("id"), new VocabularySearchAssembler(row));
        }

        if (page.isEmpty()) {
            return Uni.createFrom().item(List.of());
        }

        return repository.metadata(connection, List.copyOf(page.keySet()), pattern)
                .map(metadata -> {
                    for (Row row : metadata) {
                        page.get(row.getLong("vocabulary_id")).accept(row, criteria);
                    }

                    return page.values().stream()
                            .map(VocabularySearchAssembler::build)
                            .toList();
                });
    }
}
