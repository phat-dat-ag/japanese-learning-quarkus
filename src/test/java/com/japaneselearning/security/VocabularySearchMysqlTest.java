package com.japaneselearning.security;

import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.restassured.response.Response;
import io.vertx.mutiny.sqlclient.Pool;
import io.vertx.mutiny.sqlclient.Tuple;
import org.jose4j.jwk.RsaJsonWebKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import jakarta.inject.Inject;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
@TestProfile(VocabularyMysqlTestProfile.class)
@QuarkusTestResource(JwksTestResource.class)
@EnabledIfSystemProperty(named = "vocabulary.mysql.tests", matches = "true")
class VocabularySearchMysqlTest {
    private static final String SEARCH = "/api/v1/flashcards/search";

    @Inject
    Pool pool;

    RsaJsonWebKey signingKey;
    private String user;
    private long lesson;
    private long other;

    private String token(String role) throws Exception {
        var tokens = new JwtTestTokens(signingKey);

        return tokens.sign(tokens.claims(role));
    }

    private long execute(String sql, Object... args) {
        var rows = pool.preparedQuery(sql)
                .execute(Tuple.wrap(args))
                .await().atMost(Duration.ofSeconds(10));

        return rows.size() == 0 ? 0 : rows.iterator().next().getLong(0);
    }

    private long lesson(String code) {
        int number = ThreadLocalRandom.current().nextInt(50000, 10000000);

        execute("""
                insert into lessons(level_id,lesson_number,title,display_order)
                select id, ?, 'Lookup', ? from jlpt_levels where code=?
                """, number, number, code);

        return execute("select id from lessons where display_order=?", number);
    }

    private void assign(long id, long target) {
        execute("""
                insert into vocabulary_levels(vocabulary_id,level_id,display_order)
                select ?, level_id, 1 from lessons where id=?
                """, id, target);
        execute("""
                insert into lesson_vocabulary(lesson_id,vocabulary_id,display_order)
                values(?,?,1)
                """, target, id);
    }

    private long add(String word, String... readings) {
        String key = lesson + "-" + word;

        execute("insert into vocabulary(word,normalized_word) values(?,?)", word, key);

        long id = execute("select id from vocabulary where normalized_word=?", key);

        assign(id, lesson);

        for (int index = 0; index < readings.length; index++) {
            execute("""
                    insert into vocabulary_readings(vocabulary_id,reading,is_primary)
                    values(?,?,?)
                    """, id, readings[index], index == 0);
        }

        return id;
    }

    private Response search(String keyword, int page, int size) {
        return given().auth().oauth2(user)
                .queryParam("keyword", keyword)
                .queryParam("lessonId", lesson)
                .queryParam("page", page)
                .queryParam("size", size)
                .get(SEARCH)
                .then().statusCode(200)
                .extract().response();
    }

    private List<String> words(String keyword) {
        return search(keyword, 0, 20).jsonPath().getList("data.items.word");
    }

    @Test
    public void searchesRealMysqlThroughAuthenticatedResource() throws Exception {
        user = token("User");
        lesson = lesson("N5");
        other = lesson("N4");

        add("小学校", "しょうがっこう");
        add("学校前", "がっこうまえ");

        long school = add("学校", "がっこう", "まなびや", "まなび");

        assign(school, other);

        execute("""
                insert into vocabulary_meanings(vocabulary_id,language_code,meaning,is_primary)
                values(?,'vi','trường học',1)
                """, school);
        execute("""
                insert into vocabulary_parts_of_speech(vocabulary_id,part_of_speech_id)
                select ?, id from parts_of_speech order by id limit 1
                """, school);

        add("バス停", "バスてい");
        add("食べる", "たべる");
        add("テレビ");
        add("濁音", "か\u3099", "ﾊﾟ", "っ");
        add("記号%_\\'ー");

        assertEquals(List.of("学校", "学校前", "小学校"), words("学校"));

        for (String term : List.of("がっこう", "ガッコウ", "　ｶﾞｯｺｳ ", "か\u3099っこう")) {
            assertEquals("学校", words(term).get(0), term);
        }

        for (String term : List.of("バスてい", "ばす停", "バス停")) {
            assertEquals(List.of("バス停"), words(term));
        }

        assertEquals(List.of("学校前", "学校", "小学校"), words("学"));
        assertEquals(List.of("食べる"), words("たべる"));
        assertEquals(List.of("テレビ"), words("てれび"));
        assertTrue(words("が").contains("濁音"));
        assertEquals(List.of("濁音"), words("ぱ"));

        for (String term : List.of("か", "は", "つ", "がつこう", "' OR 1=1", "未知")) {
            assertTrue(words(term).isEmpty(), term);
        }

        for (String term : List.of("%", "_", "\\", "'", "ー")) {
            assertEquals(List.of("記号%_\\'ー"), words(term));
        }

        var result = search("まなび", 0, 10).jsonPath();

        assertEquals(1, result.getInt("data.totalElements"));
        assertEquals("まなび", result.getString("data.items[0].matchedReading"));
        assertEquals("trường học", result.getString("data.items[0].meaningVi"));
        assertEquals(1, result.getList("data.items[0].partsOfSpeech").size());
        assertTrue(result.getBoolean("data.items[0].lessons[0].matchesFilter"));
        assertFalse(result.getBoolean("data.items[0].lessons[1].matchesFilter"));
        assertEquals(0, search("未知", 0, 20).jsonPath().getInt("data.totalPages"));
        assertEquals(2, result.getList("data.items[0].levels").size());
        assertEquals(2, result.getList("data.items[0].lessons").size());
        assertEquals(8, words("　").size());
        assertEquals(List.of("テレビ"), words("ﾃﾚﾋﾞ"));
        assertEquals(List.of("テレビ"), words("テレビ"));
        assertEquals(List.of("食べる"), words("食べる"));
        assertTrue(words("たべーる").isEmpty());
        assertTrue(words("trường học").isEmpty());
        assertEquals("学校前", search("学校", 1, 1).path("data.items[0].word"));

        var beyond = search("学校", 3, 1).jsonPath();

        assertEquals(3, beyond.getInt("data.totalPages"));
        assertTrue(beyond.getList("data.items").isEmpty());

        verifyFilters(school);

        for (String term : List.of("学", "がく", "ガッコウ", "勉強")) {
            var response = given().auth().oauth2(user)
                    .queryParam("keyword", term)
                    .get(SEARCH);

            assertEquals(200, response.statusCode());
            System.out.printf("Lookup HTTP %s: %d ms%n", term, response.time());
        }
    }

    private void verifyFilters(long school) throws Exception {
        given().get(SEARCH).then().statusCode(401);
        given().auth().oauth2(token("Other")).get(SEARCH).then().statusCode(403);
        given().auth().oauth2(user)
                .get("/api/v1/flashcards/" + school)
                .then().statusCode(200);

        for (String query : List.of(
                "level=unknown", "page=-1", "size=0", "size=101",
                "page=2147483647", "lessonId=0", "keyword=" + "a".repeat(101),
                "level=N4&lessonId=" + lesson
        )) {
            given().auth().oauth2(user)
                    .get(SEARCH + "?" + query)
                    .then().statusCode(400);
        }

        given().auth().oauth2(user)
                .get(SEARCH + "?lessonId=999999999")
                .then().statusCode(404);

        for (String query : List.of(
                "page=0", "level=N4", "level=N5", "lessonId=" + other,
                "level=N4&lessonId=" + other
        )) {
            var response = given().auth().oauth2(token("Admin"))
                    .queryParam("keyword", "まなび")
                    .get(SEARCH + "?" + query)
                    .then().statusCode(200)
                    .extract().jsonPath();

            assertEquals(20, response.getInt("data.size"));
            assertTrue(response.getLong("data.totalElements") >= 1);
        }
    }
}
