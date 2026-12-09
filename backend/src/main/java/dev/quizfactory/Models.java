package dev.quizfactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Доменные модели. Мутабельные классы с публичными полями: они же сохраняются в state.json. */
public final class Models {
    private Models() {}

    /** Тема из реального источника (Wikimedia Pageviews). */
    public static class Topic {
        public String title;
        public String url;
        public String description;
        public String thumbnail;
        public long views;
        public int rank;
        public double trend;        // просмотры за день / среднее за предыдущие 7 дней
        public double weeklyAvg;
        public String date;
        public double score;        // итоговый балл популярности 0..100
        public String why;          // человекочитаемое объяснение
        public String source = "Wikimedia Pageviews API (ru.wikipedia)";
        public double viewsNorm;
        public double trendNorm;
    }

    /** Исходный материал: фрагмент текста или изображение с адресом для проверки. */
    public static class Material {
        public String id;           // m1, m2 ...
        public String type;         // TEXT | IMAGE
        public String title;
        public String text;         // для TEXT — предложение; для IMAGE — подпись
        public String url;          // страница-источник (для текста — permalink ревизии)
        public String imageUrl;
        public String license;
    }

    public static class Question {
        public String id;
        public String mechanic;     // CHOICE | TRUE_FALSE | IMAGE_GUESS
        public String template;     // cloze | tf | image | year | who — ключ для весов адаптации
        public String prompt;
        public String imageUrl;
        public String mediaStatus = "OK";   // OK | FAILED | NONE
        public String mediaError;
        public List<String> options = new ArrayList<>();
        public int correct;
        public String explanation;
        public double difficulty;   // априорная сложность 0..1
        public int answered;
        public int correctAnswers;
        public List<String> sourceIds = new ArrayList<>();
        public boolean verified;    // проверен редактором
        public boolean edited;
        public int version = 1;
    }

    public static class Quiz {
        public String id;
        public String topic;
        public String kind;         // template
        public String title;
        public String description;
        public String mechanic;
        public String createdAt;
        public String updatedAt;
        public List<Question> questions = new ArrayList<>();
        public List<Material> materials = new ArrayList<>();
        public String generationNote;   // как созданы вопросы и какие веса повлияли
        public String status = "DRAFT";        // DRAFT | IN_REVIEW | READY (вычисляется)
        public List<String> rejected = new ArrayList<>(); // промпты/картинки удалённых вопросов: не создаём повторно
    }

    public static class Answer {
        public String questionId;
        public int choice;
        public boolean correct;
        public int points;
        public int questionVersion;
        public double skillAfter;
    }

    public static class Attempt {
        public String id;
        public String quizId;
        public String startedAt;
        public boolean finished;
        public List<Answer> answers = new ArrayList<>();
    }

    public static class Adaptation {
        public double skill = 0.5;
        public double learningRate = 0.15;
        public double wViews = 0.5;
        public double wTrend = 0.5;
        public Map<String, Double> templateWeights = defaultWeights();
        public List<String> log = new ArrayList<>();

        public static Map<String, Double> defaultWeights() {
            Map<String, Double> m = new LinkedHashMap<>();
            for (String k : List.of("cloze", "tf", "image", "year", "who")) m.put(k, 1.0);
            return m;
        }
    }

    public static class State {
        public List<Quiz> quizzes = new ArrayList<>();
        public List<Attempt> attempts = new ArrayList<>();
        public Adaptation adaptation = new Adaptation();
    }

    public static class StageStatus {
        public String name;
        public String status;   // OK | FAILED | SKIPPED
        public String message;
        public StageStatus() {}
        public StageStatus(String name, String status, String error) {
            this.name = name; this.status = status; this.message = error;
        }
    }

    public static class ApiException extends RuntimeException {
        public final int status;
        public final String stage;
        public final List<StageStatus> stages;
        public ApiException(int status, String stage, String message) {
            this(status, stage, message, List.of());
        }
        public ApiException(int status, String stage, String message, List<StageStatus> stages) {
            super(message);
            this.status = status; this.stage = stage; this.stages = stages;
        }
    }
}
