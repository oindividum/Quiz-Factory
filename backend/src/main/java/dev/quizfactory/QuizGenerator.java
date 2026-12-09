package dev.quizfactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import dev.quizfactory.ArticleLoader.Article;
import dev.quizfactory.ArticleLoader.Page;
import dev.quizfactory.Models.Material;
import dev.quizfactory.Models.Question;
import dev.quizfactory.Models.Topic;

/**
 * Детерминированный генератор вопросов по шаблонам. Никакого LLM: каждый вопрос
 * собирается из фрагмента статьи, поэтому всегда ссылается на проверяемый источник.
 */
public final class QuizGenerator {
    private QuizGenerator() {}

    public record Kind(String key, String title, String description, String mechanic, double baseDifficulty) {}

    public static final List<Kind> KINDS = List.of(
            new Kind("cloze", "Пропущенное слово", "Допишите пропуск в предложении из статьи", "CHOICE", 0.45),
            new Kind("tf", "Правда или ложь", "Оцените утверждение: часть из них подменена генератором", "TRUE_FALSE", 0.4),
            new Kind("image", "Угадай по картинке", "Что изображено на фото из Википедии?", "IMAGE_GUESS", 0.5),
            new Kind("year", "Даты и годы", "Назовите год события из статьи", "CHOICE", 0.75),
            new Kind("who", "Кто есть кто", "Что скрывается за понятием из статьи?", "CHOICE", 0.6));

    public static Kind kind(String key) {
        return KINDS.stream().filter(k -> k.key.equals(key)).findFirst().orElseThrow();
    }

    public static class Result {
        public final List<Question> questions = new ArrayList<>();
        public final List<Material> materials = new ArrayList<>();
        private int counter;
        Result(int startCounter) { counter = startCounter; }

        Material add(String type, String title, String text, String url, String imageUrl, String license) {
            Material m = new Material();
            m.id = "m" + (++counter);
            m.type = type; m.title = title; m.text = text; m.url = url; m.imageUrl = imageUrl; m.license = license;
            materials.add(m);
            return m;
        }
    }

    private static final Pattern YEAR = Pattern.compile("(?<![\\d])(1[0-9]{3}|20[0-9]{2})(?![\\d])");

    public static Result generate(String key, Article a, Topic topic, List<String> otherTopics,
                                  int count, int materialCounter, java.util.Set<String> skipPrompts) {
        Kind kind = kind(key);
        Result r = new Result(materialCounter);
        Random rnd = new Random((a.title + key).hashCode());
        switch (key) {
            case "cloze" -> cloze(kind, a, r, rnd, count, skipPrompts);
            case "tf" -> truefalse(kind, a, r, rnd, count, skipPrompts);
            case "image" -> image(kind, a, topic, otherTopics, r, rnd, count, skipPrompts);
            case "year" -> year(kind, a, r, rnd, count, skipPrompts);
            case "who" -> who(kind, a, r, rnd, count, skipPrompts);
            default -> throw new IllegalArgumentException(key);
        }
        return r;
    }

    private static void cloze(Kind k, Article a, Result r, Random rnd, int count, java.util.Set<String> skip) {
        java.util.Set<String> used = new java.util.HashSet<>(); // каждый ответ используем один раз
        for (String s : a.sentences) {
            if (r.questions.size() >= count) break;
            Page answer = a.pages.stream().filter(p -> s.contains(p.title) && !used.contains(p.title)).max((x, y) -> x.title.length() - y.title.length()).orElse(null);
            if (answer == null) continue;
            List<String> wrong = pick(a.pages.stream().filter(p -> !s.contains(p.title)).map(p -> p.title).toList(), 3, rnd);
            if (wrong.size() < 3) continue;
            String prompt = s.replaceFirst(Pattern.quote(answer.title), "_____");
            used.add(answer.title);
            if (skip.contains(prompt)) continue;
            Material m = r.add("TEXT", "Предложение из статьи «" + a.title + "»", s, a.permalink, null, "CC BY-SA 4.0");
            addChoice(r, k, prompt, answer.title, wrong, "Пропущено «" + answer.title + "».", k.baseDifficulty, rnd, m.id);
        }
    }

    private static void truefalse(Kind k, Article a, Result r, Random rnd, int count, java.util.Set<String> skip) {
        boolean wantFalse = false;
        for (String s : a.sentences) {
            if (r.questions.size() >= count) break;
            String statement = s;
            String expl = "Утверждение дословно взято из статьи.";
            boolean truth = true;
            if (wantFalse) {
                Page swapped = a.pages.stream().filter(p -> s.contains(p.title)).findFirst().orElse(null);
                Page other = swapped == null ? null : a.pages.stream().filter(p -> !s.contains(p.title)).skip(rnd.nextInt(Math.max(1, a.pages.size() - 1))).findFirst()
                        .orElse(null);
                Matcher ym = YEAR.matcher(s);
                if (swapped != null && other != null) {
                    statement = s.replaceFirst(Pattern.quote(swapped.title), java.util.regex.Matcher.quoteReplacement(other.title));
                    expl = "Подмена: «" + swapped.title + "» заменено на «" + other.title + "». В статье: «" + s + "»";
                    truth = false;
                } else if (ym.find()) {
                    int y = Integer.parseInt(ym.group(1));
                    int fake = y + (rnd.nextBoolean() ? 1 : -1) * (2 + rnd.nextInt(8));
                    statement = s.substring(0, ym.start()) + fake + s.substring(ym.end());
                    expl = "Подмена года: " + y + " → " + fake + ". В статье: «" + s + "»";
                    truth = false;
                } else continue;
            }
            if (skip.contains(statement)) continue;
            Material m = r.add("TEXT", "Предложение из статьи «" + a.title + "»", s, a.permalink, null, "CC BY-SA 4.0");
            Question q = base(k, "tf", statement, m.id);
            q.options = new ArrayList<>(List.of("Верно", "Неверно"));
            q.correct = truth ? 0 : 1;
            q.explanation = expl;
            q.difficulty = clamp(k.baseDifficulty + (truth ? 0.0 : 0.1) + jitter(rnd));
            r.questions.add(q);
            wantFalse = !wantFalse;
        }
    }

    private static void image(Kind k, Article a, Topic topic, List<String> others, Result r, Random rnd, int count, java.util.Set<String> skip) {
        String prompt0 = "Какой статье Википедии соответствует эта картинка?";
        if (topic.thumbnail != null && count > 0 && !skip.contains(topic.thumbnail)) {
            List<String> wrong = pick(others.stream().filter(o -> !o.equals(topic.title)).toList(), 3, rnd);
            if (wrong.size() == 3) {
                Material m = r.add("IMAGE", topic.title, "Иллюстрация статьи «" + topic.title + "»", a.url, topic.thumbnail,
                        "Свободная лицензия, см. страницу файла в Википедии/Commons");
                Question q = addChoice(r, k, prompt0, topic.title, wrong, "Это иллюстрация статьи «" + topic.title + "».", 0.3, rnd, m.id);
                q.imageUrl = topic.thumbnail;
            }
        }
        List<Page> withImg = a.pages.stream().filter(p -> p.thumb != null).toList();
        for (Page p : withImg) {
            if (skip.contains(p.thumb)) continue;
            if (r.questions.size() >= count) break;
            List<String> wrong = pick(a.pages.stream().map(x -> x.title).filter(t -> !t.equals(p.title)).toList(), 3, rnd);
            if (wrong.size() < 3) {
                List<String> extra = new ArrayList<>(others);
                Collections.shuffle(extra, rnd);
                for (String o : extra) if (wrong.size() < 3 && !o.equals(p.title) && !wrong.contains(o)) wrong.add(o);
            }
            if (wrong.size() < 3) continue;
            Material m = r.add("IMAGE", p.title, "Иллюстрация статьи «" + p.title + "»", p.fileUrl != null ? p.fileUrl : p.url, p.thumb,
                    "Свободная лицензия, см. страницу файла в Википедии/Commons");
            Question q = addChoice(r, k, "Что изображено на картинке?", p.title, wrong,
                    "«" + p.title + "»" + (p.description != null ? " — " + p.description : "") + ". Упоминается в статье «" + a.title + "».",
                    k.baseDifficulty, rnd, m.id);
            q.imageUrl = p.thumb;
        }
    }

    private static void year(Kind k, Article a, Result r, Random rnd, int count, java.util.Set<String> skip) {
        for (String s : a.sentences) {
            if (r.questions.size() >= count) break;
            Matcher m = YEAR.matcher(s);
            if (!m.find()) continue;
            int y = Integer.parseInt(m.group(1));
            String prompt = "В каком году? " + s.substring(0, m.start()) + "_____" + s.substring(m.end());
            if (skip.contains(prompt)) continue;
            List<Integer> offs = new ArrayList<>(List.of(-10, -5, -3, -2, -1, 1, 2, 3, 5, 10));
            Collections.shuffle(offs, rnd);
            List<String> wrong = new ArrayList<>();
            for (int o : offs) if (wrong.size() < 3 && y + o <= 2100) wrong.add(String.valueOf(y + o));
            Material mat = r.add("TEXT", "Предложение из статьи «" + a.title + "»", s, a.permalink, null, "CC BY-SA 4.0");
            addChoice(r, k, prompt, String.valueOf(y), wrong, "Правильный год — " + y + ".", k.baseDifficulty, rnd, mat.id);
        }
    }

    private static void who(Kind k, Article a, Result r, Random rnd, int count, java.util.Set<String> skip) {
        List<Page> described = a.pages.stream().filter(p -> p.description != null && p.description.length() > 3).toList();
        for (Page p : described) {
            if (r.questions.size() >= count) break;
            String head = p.description.split("[ ,]")[0].toLowerCase();
            List<String> far = described.stream().map(x -> x.description).filter(d -> !d.split("[ ,]")[0].toLowerCase().equals(head)).distinct().toList();
            List<String> wrong = pick(far, 3, rnd);
            if (wrong.size() < 3) wrong = pick(described.stream().filter(x -> !x.description.equalsIgnoreCase(p.description)).map(x -> x.description).distinct().toList(), 3, rnd);
            if (wrong.size() < 3) continue;
            String prompt = "В статье «" + a.title + "» упоминается «" + p.title + "». Что это?";
            if (skip.contains(prompt)) continue;
            Material pm = r.add("TEXT", "Краткое описание страницы «" + p.title + "»", p.description, p.url, null, "CC BY-SA 4.0 / CC0 (Wikidata)");
            String ctx = a.sentences.stream().filter(s -> s.contains(p.title)).findFirst().orElse(null);
            Question q = addChoice(r, k, prompt, p.description, wrong, "«" + p.title + "» — " + p.description + ".", k.baseDifficulty, rnd, pm.id);
            if (ctx != null) {
                Material cm = r.add("TEXT", "Контекст в статье «" + a.title + "»", ctx, a.permalink, null, "CC BY-SA 4.0");
                q.sourceIds.add(cm.id);
            }
        }
    }

    private static Question base(Kind k, String template, String prompt, String sourceId) {
        Question q = new Question();
        q.mechanic = k.mechanic;
        q.template = template;
        q.prompt = prompt;
        q.mediaStatus = "NONE";
        q.sourceIds.add(sourceId);
        return q;
    }

    private static Question addChoice(Result r, Kind k, String prompt, String right, List<String> wrong, String expl,
                                      double diff, Random rnd, String sourceId) {
        Question q = base(k, k.key, prompt, sourceId);
        List<String> opts = new ArrayList<>(wrong);
        opts.add(right);
        Collections.shuffle(opts, rnd);
        q.options = opts;
        q.correct = opts.indexOf(right);
        q.explanation = expl;
        q.difficulty = clamp(diff + jitter(rnd));
        r.questions.add(q);
        return q;
    }

    private static List<String> pick(List<String> pool, int n, Random rnd) {
        List<String> c = new ArrayList<>(pool);
        Collections.shuffle(c, rnd);
        return new ArrayList<>(c.subList(0, Math.min(n, c.size())));
    }

    private static double jitter(Random rnd) { return (rnd.nextDouble() - 0.5) * 0.2; }

    private static double clamp(double d) { return Math.round(Math.max(0.05, Math.min(0.95, d)) * 100) / 100.0; }

    /** Для UI: ключи → описания шаблонов. */
    public static Map<String, String> kindTitles() {
        Map<String, String> m = new LinkedHashMap<>();
        KINDS.forEach(k -> m.put(k.key, k.title));
        return m;
    }
}
