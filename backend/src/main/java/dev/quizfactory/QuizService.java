package dev.quizfactory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;

import dev.quizfactory.ArticleLoader.Article;
import dev.quizfactory.Models.Adaptation;
import dev.quizfactory.Models.Answer;
import dev.quizfactory.Models.ApiException;
import dev.quizfactory.Models.Attempt;
import dev.quizfactory.Models.Material;
import dev.quizfactory.Models.Question;
import dev.quizfactory.Models.Quiz;
import dev.quizfactory.Models.StageStatus;
import dev.quizfactory.Models.Topic;

@Service
public class QuizService {
    private static final int BASE_COUNT = 6;
    private final Store store;
    private final TopicService topics;
    private final ArticleLoader loader;
    private final WikiClient wiki;

    public QuizService(Store store, TopicService topics, ArticleLoader loader, WikiClient wiki) {
        this.store = store;
        this.topics = topics;
        this.loader = loader;
        this.wiki = wiki;
    }

    public record Generation(Topic topic, List<Quiz> quizzes, List<StageStatus> stages, boolean ok) {}

    // ---------- создание ----------

    /** @param fail имитация сбоя для проверки обработки ошибок: materials | media | ключ шаблона (cloze, tf, image, year, who) */
    public synchronized Generation generate(String title, String fail) {
        List<StageStatus> stages = new ArrayList<>();
        Topic topic = topics.find(title);
        Adaptation ad = store.state().adaptation;
        learnFromSelection(topic, ad);

        Article article;
        try {
            if ("materials".equals(fail)) throw new ApiException(502, "materials", "Имитация сбоя загрузки материалов");
            article = loader.load(topic.title);
            stages.add(new StageStatus("Загрузка материалов", "OK", null));
        } catch (ApiException e) {
            stages.add(new StageStatus("Загрузка материалов", "FAILED", e.getMessage()));
            for (QuizGenerator.Kind k : QuizGenerator.KINDS) stages.add(new StageStatus("Квиз: " + k.title(), "SKIPPED", null));
            throw new ApiException(502, "Загрузка материалов", "Не удалось загрузить материалы: " + e.getMessage(), stages);
        }
        if (article.sentences.size() < 3) {
            stages.add(new StageStatus("Выделение фактов", "FAILED", "В статье слишком мало подходящих предложений"));
            throw new ApiException(422, "Выделение фактов", "Недостаточно материала для квизов", stages);
        }
        stages.add(new StageStatus("Выделение фактов", "OK", article.sentences.size() + " предложений, " + article.pages.size() + " связанных страниц"));

        List<String> others = topics.topics(false).stream().map(t -> t.title).filter(x -> !x.equals(topic.title)).toList();
        List<Quiz> result = new ArrayList<>();
        boolean ok = true;
        for (QuizGenerator.Kind kind : QuizGenerator.KINDS) {
            String stage = "Квиз: " + kind.title();
            try {
                if (kind.key().equals(fail)) throw new IllegalStateException("Имитация сбоя генерации");
                Quiz q = buildQuiz(topic, article, kind, others, ad);
                result.add(q);
                stages.add(new StageStatus(stage, "OK", q.questions.size() + " вопросов"));
            } catch (RuntimeException e) {
                ok = false;
                stages.add(new StageStatus(stage, "FAILED", e.getMessage()));
            }
        }
        boolean mediaOk = true;
        for (Quiz q : result) mediaOk &= checkMedia(q, "media".equals(fail));
        stages.add(new StageStatus("Проверка медиа", mediaOk ? "OK" : "FAILED", mediaOk ? null : "Часть картинок недоступна — повторите проверку"));
        ok &= mediaOk;
        result.forEach(this::refreshStatus);
        store.save();
        return new Generation(topic, result, stages, ok);
    }

    private Quiz buildQuiz(Topic topic, Article article, QuizGenerator.Kind kind, List<String> others, Adaptation ad) {
        Quiz quiz = store.state().quizzes.stream().filter(q -> q.topic.equals(topic.title) && q.kind.equals(kind.key())).findFirst().orElse(null);
        boolean isNew = quiz == null;
        if (isNew) {
            quiz = new Quiz();
            quiz.id = UUID.randomUUID().toString().substring(0, 8);
            quiz.topic = topic.title;
            quiz.kind = kind.key();
            quiz.title = kind.title() + ": " + topic.title;
            quiz.description = kind.description();
            quiz.mechanic = kind.mechanic();
            quiz.createdAt = Store.now();
        }
        double w = ad.templateWeights.getOrDefault(kind.key(), 1.0);
        int target = (int) Math.max(3, Math.min(9, Math.round(BASE_COUNT * w)));
        List<Question> kept = new ArrayList<>(quiz.questions.stream().filter(x -> x.verified || x.edited).toList());
        Set<String> skip = new HashSet<>(quiz.rejected);
        kept.forEach(x -> { skip.add(x.prompt); if (x.imageUrl != null) skip.add(x.imageUrl); });
        quiz.materials.removeIf(m -> kept.stream().noneMatch(x -> x.sourceIds.contains(m.id)));
        int counter = quiz.materials.stream().mapToInt(m -> Integer.parseInt(m.id.substring(1))).max().orElse(0);
        QuizGenerator.Result res = QuizGenerator.generate(kind.key(), article, topic, others, Math.max(0, target - kept.size()), counter, skip);
        if (kept.size() + res.questions.size() == 0)
            throw new IllegalStateException("В статье недостаточно материала для шаблона «" + kind.title() + "»");
        res.questions.forEach(x -> x.id = UUID.randomUUID().toString().substring(0, 8));
        // только материалы, на которые реально ссылаются новые вопросы
        res.materials.removeIf(m -> res.questions.stream().noneMatch(x -> x.sourceIds.contains(m.id)));
        quiz.questions = new ArrayList<>(kept);
        quiz.questions.addAll(res.questions);
        quiz.materials.addAll(res.materials);
        quiz.updatedAt = Store.now();
        quiz.generationNote = String.format(java.util.Locale.ROOT,
                "Тема «%s» (%s, балл %.1f) → статья-источник (ревизия зафиксирована ссылкой) → шаблон «%s». "
                        + "Вес шаблона %.2f → целевое число вопросов %d; сохранено ваших/проверенных: %d; новых: %d; отклонённых ранее пропущено: %d.",
                topic.title, topic.source, topic.score, kind.title(), w, target, kept.size(), res.questions.size(), quiz.rejected.size());
        if (isNew) store.state().quizzes.add(quiz);
        return quiz;
    }

    private boolean checkMedia(Quiz quiz, boolean simulateFail) {
        boolean ok = true;
        boolean simulated = false;
        for (Question q : quiz.questions) {
            if (q.imageUrl == null || "OK".equals(q.mediaStatus) && q.verified) continue;
            boolean reachable = !(simulateFail && !simulated) && wiki.mediaReachable(q.imageUrl);
            if (simulateFail && !simulated) simulated = true;
            q.mediaStatus = reachable ? "OK" : "FAILED";
            q.mediaError = reachable ? null : "Картинка недоступна: " + q.imageUrl;
            ok &= reachable;
        }
        return ok;
    }

    public synchronized Quiz retryMedia(String quizId) {
        Quiz quiz = quiz(quizId);
        if (!checkMedia(quiz, false)) {
            store.save();
            throw new ApiException(502, "Проверка медиа", "Картинки по-прежнему недоступны");
        }
        refreshStatus(quiz);
        store.save();
        return quiz;
    }

    // ---------- чтение/редактирование ----------

    public synchronized List<Quiz> quizzes(String topic) {
        return store.state().quizzes.stream().filter(q -> topic == null || q.topic.equals(topic)).toList();
    }

    public synchronized Quiz quiz(String id) {
        return store.state().quizzes.stream().filter(q -> q.id.equals(id)).findFirst()
                .orElseThrow(() -> new ApiException(404, "quiz", "Квиз не найден"));
    }

    private Question question(Quiz quiz, String qid) {
        return quiz.questions.stream().filter(q -> q.id.equals(qid)).findFirst()
                .orElseThrow(() -> new ApiException(404, "question", "Вопрос не найден"));
    }

    public record Edit(String prompt, List<String> options, Integer correct, String explanation, Boolean verified) {}

    public synchronized Quiz editQuestion(String quizId, String qid, Edit e) {
        Quiz quiz = quiz(quizId);
        Question q = question(quiz, qid);
        Adaptation ad = store.state().adaptation;
        boolean contentChanged = false;
        if (e.prompt() != null && !e.prompt().equals(q.prompt)) {
            if (e.prompt().isBlank()) throw new ApiException(400, "edit", "Текст вопроса не может быть пустым");
            q.prompt = e.prompt(); contentChanged = true;
        }
        if (e.options() != null && !e.options().equals(q.options)) {
            if (e.options().size() < 2 || e.options().stream().anyMatch(String::isBlank))
                throw new ApiException(400, "edit", "Нужно минимум два непустых варианта ответа");
            q.options = new ArrayList<>(e.options()); contentChanged = true;
        }
        if (e.correct() != null && e.correct() != q.correct) { q.correct = e.correct(); contentChanged = true; }
        if (q.correct < 0 || q.correct >= q.options.size())
            throw new ApiException(400, "edit", "Правильный ответ должен быть одним из вариантов");
        if (e.explanation() != null && !e.explanation().equals(q.explanation)) { q.explanation = e.explanation(); contentChanged = true; }
        if (contentChanged) {
            q.edited = true;
            q.verified = false; // правка требует повторной проверки
            q.version++;
            q.answered = 0; q.correctAnswers = 0; // статистика относилась к старой формулировке
            bumpWeight(ad, q.template, -0.05, "правка вопроса");
        }
        if (e.verified() != null && e.verified() != q.verified) {
            q.verified = e.verified();
            if (q.verified && !contentChanged) bumpWeight(ad, q.template, 0.05, "вопрос принят без правок");
        }
        quiz.updatedAt = Store.now();
        refreshStatus(quiz);
        store.save();
        return quiz;
    }

    public synchronized Quiz deleteQuestion(String quizId, String qid) {
        Quiz quiz = quiz(quizId);
        Question q = question(quiz, qid);
        quiz.questions.remove(q);
        quiz.rejected.add(q.imageUrl != null ? q.imageUrl : q.prompt);
        bumpWeight(store.state().adaptation, q.template, -0.1, "вопрос отклонён");
        refreshStatus(quiz);
        store.save();
        return quiz;
    }

    private void bumpWeight(Adaptation ad, String template, double delta, String reason) {
        double old = ad.templateWeights.getOrDefault(template, 1.0);
        double now = Math.round(Math.max(0.5, Math.min(1.5, old + delta)) * 100) / 100.0;
        ad.templateWeights.put(template, now);
        log(ad, String.format(java.util.Locale.ROOT, "Редактор: %s → вес шаблона «%s» %.2f → %.2f", reason, template, old, now));
    }

    private void learnFromSelection(Topic t, Adaptation ad) {
        double step = 0.05;
        boolean trend = t.trendNorm > t.viewsNorm;
        double wv = ad.wViews + (trend ? -step : step);
        wv = Math.max(0.2, Math.min(0.8, wv));
        ad.wViews = Math.round(wv * 100) / 100.0;
        ad.wTrend = Math.round((1 - wv) * 100) / 100.0;
        log(ad, String.format(java.util.Locale.ROOT, "Редактор выбрал «%s» (%s сильнее) → веса: охват %.2f, всплеск %.2f",
                t.title, trend ? "всплеск" : "охват", ad.wViews, ad.wTrend));
    }

    private void log(Adaptation ad, String msg) {
        ad.log.add(0, Store.now() + " " + msg);
        while (ad.log.size() > 50) ad.log.remove(ad.log.size() - 1);
    }

    void refreshStatus(Quiz quiz) {
        long verified = quiz.questions.stream().filter(q -> q.verified).count();
        boolean media = quiz.questions.stream().noneMatch(q -> "FAILED".equals(q.mediaStatus));
        quiz.status = quiz.questions.isEmpty() ? "DRAFT"
                : verified == quiz.questions.size() && media ? "READY" : verified > 0 ? "IN_REVIEW" : "DRAFT";
    }

    // ---------- прохождение ----------

    public record PlayQuestion(String id, String mechanic, String prompt, String imageUrl, List<String> options, int points) {}
    public record Next(PlayQuestion question, int answered, int total, double skill, boolean finished, String attemptId) {}
    public record Verdict(boolean correct, int correctIndex, String explanation, int points, List<Material> sources,
                          double skillBefore, double skillAfter, double questionDifficulty) {}
    public record Review(String questionId, String prompt, String yourAnswer, String rightAnswer, boolean correct, int points,
                         boolean editedSince, List<Material> sources) {}
    public record Result(Attempt attempt, int score, int max, List<Review> review, double skill) {}

    public static int points(Question q) { return "IMAGE_GUESS".equals(q.mechanic) ? 2 : 1; }

    private List<Question> playable(Quiz quiz) {
        return quiz.questions.stream().filter(q -> !"FAILED".equals(q.mediaStatus)).toList();
    }

    public synchronized Next start(String quizId) {
        Quiz quiz = quiz(quizId);
        if (playable(quiz).isEmpty()) throw new ApiException(409, "play", "В квизе нет вопросов, доступных для прохождения");
        Attempt a = new Attempt();
        a.id = UUID.randomUUID().toString().substring(0, 8);
        a.quizId = quizId;
        a.startedAt = Store.now();
        store.state().attempts.add(a);
        store.save();
        return next(a.id);
    }

    private Attempt attempt(String id) {
        return store.state().attempts.stream().filter(a -> a.id.equals(id)).findFirst()
                .orElseThrow(() -> new ApiException(404, "attempt", "Прохождение не найдено"));
    }

    /** Эффективная сложность: априорная оценка смешивается с долей ошибок игроков (чем больше ответов, тем больше доверия к ним). */
    static double effectiveDifficulty(Question q) {
        if (q.answered == 0) return q.difficulty;
        double empirical = 1.0 - (double) q.correctAnswers / q.answered;
        double wEmp = q.answered / (q.answered + 3.0);
        return Math.round(((1 - wEmp) * q.difficulty + wEmp * empirical) * 100) / 100.0;
    }

    public synchronized Next next(String attemptId) {
        Attempt a = attempt(attemptId);
        Quiz quiz = quiz(a.quizId);
        Set<String> done = new HashSet<>(a.answers.stream().map(x -> x.questionId).toList());
        List<Question> all = playable(quiz);
        double skill = store.state().adaptation.skill;
        Question next = all.stream().filter(q -> !done.contains(q.id))
                .min(java.util.Comparator.comparingDouble(q -> Math.abs(effectiveDifficulty(q) - skill))).orElse(null);
        if (next == null) {
            a.finished = true;
            store.save();
            return new Next(null, a.answers.size(), all.size(), skill, true, a.id);
        }
        return new Next(new PlayQuestion(next.id, next.mechanic, next.prompt, next.imageUrl, next.options, points(next)),
                a.answers.size(), all.size(), skill, false, a.id);
    }

    public synchronized Verdict answer(String attemptId, String qid, int choice) {
        Attempt a = attempt(attemptId);
        Quiz quiz = quiz(a.quizId);
        Question q = question(quiz, qid);
        if (a.answers.stream().anyMatch(x -> x.questionId.equals(qid)))
            throw new ApiException(409, "answer", "На этот вопрос уже отвечено");
        if (choice < 0 || choice >= q.options.size()) throw new ApiException(400, "answer", "Нет такого варианта");
        Adaptation ad = store.state().adaptation;
        double d = effectiveDifficulty(q);
        boolean right = choice == q.correct;
        double expected = 1 / (1 + Math.exp(-6 * (ad.skill - d)));
        double before = ad.skill;
        ad.skill = Math.round(Math.max(0.05, Math.min(0.95, ad.skill + ad.learningRate * ((right ? 1 : 0) - expected))) * 1000) / 1000.0;
        q.answered++;
        if (right) q.correctAnswers++;
        Answer an = new Answer();
        an.questionId = qid; an.choice = choice; an.correct = right; an.points = right ? points(q) : 0;
        an.questionVersion = q.version; an.skillAfter = ad.skill;
        a.answers.add(an);
        log(ad, String.format(java.util.Locale.ROOT, "Игрок: %s на вопрос сложности %.2f → уровень игрока %.3f → %.3f",
                right ? "верно" : "ошибка", d, before, ad.skill));
        store.save();
        return new Verdict(right, q.correct, q.explanation, an.points, sources(quiz, q), before, ad.skill, d);
    }

    private List<Material> sources(Quiz quiz, Question q) {
        return quiz.materials.stream().filter(m -> q.sourceIds.contains(m.id)).toList();
    }

    public synchronized Result result(String attemptId) {
        Attempt a = attempt(attemptId);
        Quiz quiz = quiz(a.quizId);
        List<Review> review = new ArrayList<>();
        int score = 0, max = 0;
        for (Answer an : a.answers) {
            Question q = quiz.questions.stream().filter(x -> x.id.equals(an.questionId)).findFirst().orElse(null);
            if (q == null) continue;
            score += an.points;
            max += points(q);
            review.add(new Review(q.id, q.prompt, q.options.get(Math.min(an.choice, q.options.size() - 1)), q.options.get(q.correct),
                    an.correct, an.points, q.version != an.questionVersion, sources(quiz, q)));
        }
        return new Result(a, score, max, review, store.state().adaptation.skill);
    }

    public synchronized Map<String, Object> adaptation() {
        Adaptation ad = store.state().adaptation;
        return Map.of("skill", ad.skill, "learningRate", ad.learningRate, "wViews", ad.wViews, "wTrend", ad.wTrend,
                "templateWeights", ad.templateWeights, "log", ad.log,
                "initial", Map.of("skill", 0.5, "wViews", 0.5, "wTrend", 0.5, "templateWeight", 1.0),
                "stateFile", "backend/data/state.json");
    }
}
