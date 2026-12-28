package com.japaneselearning.flashcard.resource;

import com.japaneselearning.common.resource.BaseResource;
import com.japaneselearning.flashcard.search.VocabularySearchCriteria;
import com.japaneselearning.flashcard.search.VocabularySearchService;
import com.japaneselearning.flashcard.service.FlashcardService;
import com.japaneselearning.flashcard.service.PersonalFlashcardService;

import io.smallrye.mutiny.Uni;

import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

@Tag(name = "Flashcards")
@Path("/api/v1/flashcards")
@Produces(MediaType.APPLICATION_JSON)
public class FlashcardResource extends BaseResource {

    private final FlashcardService flashcardService;
    private final PersonalFlashcardService personalCards;
    private final FlashcardIdentity identity;
    private final VocabularySearchService vocabularySearchService;

    public FlashcardResource(
            FlashcardService flashcardService,
            PersonalFlashcardService personalCards,
            FlashcardIdentity identity,
            VocabularySearchService searchService
    ) {
        this.flashcardService = flashcardService;
        this.personalCards = personalCards;
        this.identity = identity;
        this.vocabularySearchService = searchService;
    }

    @GET
    @Path("/search")
    @Operation(summary = "Search curriculum vocabulary")
    public Uni<Response> searchVocabulary(
            @QueryParam("keyword")
            String keyword,

            @QueryParam("level")
            String level,

            @QueryParam("lessonId")
            Long lessonId,

            @QueryParam("page")
            @DefaultValue("0")
            int page,

            @QueryParam("size")
            @DefaultValue("20")
            int size
    ) {
        var criteria = new VocabularySearchCriteria(
                keyword, level, lessonId, page, size
        );

        return vocabularySearchService.search(criteria).map(this::success);
    }

    @GET
    @Operation(summary = "List flashcards")
    public Uni<Response> getFlashcards(
            @QueryParam("level")
            String level,

            @QueryParam("lesson")
            Integer lesson,

            @QueryParam("page")
            @DefaultValue("0")
            int page,

            @QueryParam("size")
            @DefaultValue("20")
            int size,

            @QueryParam("includeLearning")
            @DefaultValue("false")
            boolean includeLearning
    ) {
        if (includeLearning) {
            return personalCards.list(
                    identity.subject(), level, lesson, page, size
            ).map(this::personal);
        }

        return flashcardService
                .getFlashcards(level, lesson, page, size)
                .map(this::success);
    }

    @GET
    @Path("/{id}")
    @Operation(summary = "Get vocabulary flashcard detail")
    public Uni<Response> getFlashcard(
            @PathParam("id")
            Long flashcardId,

            @QueryParam("includeLearning")
            @DefaultValue("false")
            boolean includeLearning
    ) {
        if (includeLearning) {
            return personalCards
                    .detail(identity.subject(), flashcardId)
                    .map(this::personal);
        }

        return flashcardService
                .getFlashcard(flashcardId)
                .map(this::success);
    }

    private Response personal(Object data) {
        return Response.fromResponse(success(data))
                .header("Cache-Control", "private, no-store")
                .build();
    }
}
