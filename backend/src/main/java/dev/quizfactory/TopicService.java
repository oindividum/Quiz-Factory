package dev.quizfactory;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

import org.springframework.stereotype.Service;

import dev.quizfactory.Models.Adaptation;
import dev.quizfactory.Models.ApiException;
import dev.quizfactory.Models.Topic;
import tools.jackson.databind.JsonNode;

@Service
public class TopicService {
    private static final int LIMIT = 20;
    private final WikiClient wiki;
    private final Store store;
    private List<Topic> raw;
    private long loadedAt;

    public TopicService(WikiClient wiki, Store store) {
        this.wiki = wiki;
        this.store = store;
    }

    /** Список тем; баллы пересчитываются с текущими весами факторов (адаптация). */
    public synchronized List<Topic> topics(boolean refresh) {
        if (refresh || raw == null || System.currentTimeMillis() - loadedAt > 15 * 60 * 1000) {
            raw = load();
            loadedAt = System.currentTimeMillis();
        }
        Adaptation a = store.state().adaptation;
        for (Topic t : raw) score(t, a);
        List<Topic> out = new ArrayList<>(raw);
        out.sort(Comparator.comparingDouble((Topic t) -> t.score).reversed());
        return out;
    }

    public synchronized Topic find(String title) {
        return topics(false).stream().filter(t -> t.title.equals(title)).findFirst()
                .orElseThrow(() -> new ApiException(404, "topic", "Тема не найдена в текущем списке: " + title));
    }

    static void score(Topic t, Adaptation a) {
        double sum = a.wViews + a.wTrend;
        t.score = Math.round(1000.0 * 100 * (a.wViews * t.viewsNorm + a.wTrend * t.trendNorm) / sum) / 1000.0;
        t.why = String.format(Locale.ROOT,
                "%,d просмотров за %s (место №%d в топе Википедии). Динамика: ×%.1f к среднему за 7 предыдущих дней (%,.0f/день). "
                        + "Балл = %.0f%%·охват(%.2f) + %.0f%%·всплеск(%.2f).",
                t.views, t.date, t.rank, t.trend, t.weeklyAvg,
                100 * a.wViews / sum, t.viewsNorm, 100 * a.wTrend / sum, t.trendNorm);
    }

    private List<Topic> load() {
        LocalDate day = LocalDate.now().minusDays(1);
        JsonNode top = null;
        for (int i = 0; i < 4 && top == null; i++, day = day.minusDays(1)) {
            top = wiki.get("topics", String.format("https://wikimedia.org/api/rest_v1/metrics/pageviews/top/%s.wikipedia/all-access/%04d/%02d/%02d",
                    wiki.lang, day.getYear(), day.getMonthValue(), day.getDayOfMonth()));
        }
        if (top == null) throw new ApiException(502, "topics", "Wikimedia пока не опубликовала топ просмотров");
        final LocalDate used = day.plusDays(1);
        List<Topic> list = new ArrayList<>();
        for (JsonNode n : top.path("items").path(0).path("articles")) {
            String art = n.path("article").asString("");
            if (art.contains(":") || art.equals("Заглавная_страница") || art.equals("Main_Page")) continue;
            Topic t = new Topic();
            t.title = art.replace('_', ' ');
            t.url = wiki.articleUrl(t.title);
            t.views = n.path("views").asLong();
            t.rank = n.path("rank").asInt();
            t.date = used.toString();
            list.add(t);
            if (list.size() == LIMIT) break;
        }
        applyTrend(list, used);
        // небольшой пул, чтобы не упереться в лимиты Wikimedia
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(3);
        try {
            List<CompletableFuture<Void>> jobs = new ArrayList<>();
            for (Topic t : list) jobs.add(CompletableFuture.runAsync(() -> enrich(t), pool));
            jobs.forEach(CompletableFuture::join);
        } finally {
            pool.shutdown();
        }
        double maxLog = list.stream().mapToDouble(t -> Math.log(t.views)).max().orElse(1);
        double minLog = list.stream().mapToDouble(t -> Math.log(t.views)).min().orElse(0);
        for (Topic t : list) {
            t.viewsNorm = round(maxLog == minLog ? 1 : (Math.log(t.views) - minLog) / (maxLog - minLog));
            // трендовый норматив: ×1 → 0, ×5 и выше → 1
            t.trendNorm = round(Math.max(0, Math.min(1, Math.log(Math.max(t.trend, 1)) / Math.log(5))));
        }
        return list;
    }

    private void enrich(Topic t) {
        try {
            JsonNode s = wiki.get("topics", wiki.wikiHost() + "/api/rest_v1/page/summary/" + WikiClient.enc(t.title.replace(' ', '_')));
            if (s != null) {
                t.description = s.path("description").asString(s.path("extract").asString("").split("(?<=\\.)\\s")[0]);
                t.thumbnail = s.path("thumbnail").path("source").asString(null);
            }
        } catch (ApiException ignored) { /* описание необязательно */ }
    }

    /**
     * Всплеск = просмотры за день / среднее за 7 предыдущих дней. История берётся из ежедневных топ-1000;
     * если статьи в топе того дня не было, подставляем просмотры последней позиции топа (верхняя граница → оценка осторожная).
     */
    private void applyTrend(List<Topic> list, LocalDate used) {
        double[] sum = new double[list.size()];
        int days = 0;
        for (int i = 1; i <= 7; i++) {
            LocalDate d = used.minusDays(i);
            try {
                JsonNode top = wiki.get("topics", String.format("https://wikimedia.org/api/rest_v1/metrics/pageviews/top/%s.wikipedia/all-access/%04d/%02d/%02d",
                        wiki.lang, d.getYear(), d.getMonthValue(), d.getDayOfMonth()));
                if (top == null) continue;
                java.util.Map<String, Long> views = new java.util.HashMap<>();
                long floor = Long.MAX_VALUE;
                for (JsonNode n : top.path("items").path(0).path("articles")) {
                    long v = n.path("views").asLong();
                    views.put(n.path("article").asString(""), v);
                    floor = Math.min(floor, v);
                }
                for (int k = 0; k < list.size(); k++) sum[k] += views.getOrDefault(list.get(k).title.replace(' ', '_'), floor);
                days++;
            } catch (ApiException ignored) { /* день пропускаем */ }
        }
        for (int k = 0; k < list.size(); k++) {
            Topic t = list.get(k);
            t.weeklyAvg = days > 0 ? Math.round(sum[k] / days) : t.views;
            t.trend = round(days > 0 && t.weeklyAvg > 0 ? t.views / t.weeklyAvg : 1);
        }
    }

    private static double round(double d) { return Math.round(d * 100) / 100.0; }
}
