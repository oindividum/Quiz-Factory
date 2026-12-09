package dev.quizfactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dev.quizfactory.ArticleLoader.Article;
import dev.quizfactory.ArticleLoader.Page;
import dev.quizfactory.Models.Question;
import dev.quizfactory.Models.Topic;

class QuizGeneratorTest {
    private static Page page(String title, String desc) {
        Page p = new Page();
        p.title = title; p.description = desc; p.url = "https://example.org/" + title;
        return p;
    }

    private static Article article() {
        Article a = new Article();
        a.title = "Тема"; a.url = "https://example.org/Тема"; a.permalink = "https://example.org/?oldid=1";
        a.sentences = List.of(
                "Фильм режиссёра Альфа вышел в прокат в 2012 году и собрал рекордные сборы по всему миру.",
                "Главную роль в картине сыграл актёр Бета, получивший за неё несколько наград и премий.",
                "Съёмки проходили в городе Гамма, а музыку к фильму написал композитор Дельта в 2010 году.");
        a.pages = List.of(page("Альфа", "режиссёр"), page("Бета", "актёр"), page("Гамма", "город"),
                page("Дельта", "композитор"), page("Эпсилон", "река"));
        return a;
    }

    @Test
    void everyQuestionPointsToExistingMaterial() {
        for (QuizGenerator.Kind k : QuizGenerator.KINDS) {
            QuizGenerator.Result r = QuizGenerator.generate(k.key(), article(), new Topic(), List.of("Другая тема"), 6, 0, Set.of());
            for (Question q : r.questions) {
                assertFalse(q.sourceIds.isEmpty(), k.key());
                assertTrue(r.materials.stream().anyMatch(m -> q.sourceIds.contains(m.id)), k.key());
                assertTrue(q.correct >= 0 && q.correct < q.options.size(), k.key());
            }
        }
    }

    @Test
    void yearQuestionHidesYearAndKeepsItAsCorrectAnswer() {
        QuizGenerator.Result r = QuizGenerator.generate("year", article(), new Topic(), List.of(), 6, 0, Set.of());
        assertEquals(2, r.questions.size());
        Question q = r.questions.get(0);
        assertTrue(q.prompt.contains("_____"));
        assertEquals("2012", q.options.get(q.correct));
        assertEquals(4, q.options.stream().distinct().count());
    }

    @Test
    void skippedPromptsAreNotRegenerated() {
        QuizGenerator.Result first = QuizGenerator.generate("year", article(), new Topic(), List.of(), 6, 0, Set.of());
        Set<String> skip = Set.of(first.questions.get(0).prompt);
        QuizGenerator.Result second = QuizGenerator.generate("year", article(), new Topic(), List.of(), 6, 0, skip);
        assertEquals(first.questions.size() - 1, second.questions.size());
    }

    @Test
    void falseStatementDiffersFromSourceAndExplainsSubstitution() {
        QuizGenerator.Result r = QuizGenerator.generate("tf", article(), new Topic(), List.of(), 6, 0, Set.of());
        Question f = r.questions.stream().filter(q -> q.correct == 1).findFirst().orElseThrow();
        assertTrue(f.explanation.contains("В статье"));
        assertFalse(r.materials.stream().anyMatch(m -> m.text.equals(f.prompt)));
    }

    @Test
    void effectiveDifficultyBlendsPlayerResults() {
        Question q = new Question();
        q.difficulty = 0.5;
        assertEquals(0.5, QuizService.effectiveDifficulty(q));
        q.answered = 3; q.correctAnswers = 0; // все ошиблись → вопрос сложнее
        assertEquals(0.75, QuizService.effectiveDifficulty(q));
    }

    @Test
    void splitsArticleIntoCleanSentences() {
        String text = "Заголовок\nФильм вышел в прокат в 2012 году [1] (премьера состоялась позже) и стал очень популярным. Второе предложение достаточно длинное для включения в список.";
        List<String> s = ArticleLoader.sentences(text);
        assertEquals(2, s.size());
        assertFalse(s.get(0).contains("[1]"));
        assertFalse(s.get(0).contains("премьера"));
    }
}
