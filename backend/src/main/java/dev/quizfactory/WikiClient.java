package dev.quizfactory;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import dev.quizfactory.Models.ApiException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Тонкий HTTP-клиент к публичным API Википедии/Викимедиа (ключи не нужны). */
@Component
public class WikiClient {
    private static final long CACHE_MS = 15 * 60 * 1000;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    private final JsonMapper mapper;
    private final Map<String, Object[]> cache = new ConcurrentHashMap<>();
    public final String lang;

    public WikiClient(JsonMapper mapper, @Value("${quiz.wiki-lang:ru}") String lang) {
        this.mapper = mapper;
        this.lang = lang;
    }

    public static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    public String wikiHost() { return "https://" + lang + ".wikipedia.org"; }

    public String articleUrl(String title) { return wikiHost() + "/wiki/" + enc(title.replace(' ', '_')); }

    public JsonNode get(String stage, String url) {
        Object[] hit = cache.get(url);
        if (hit != null && System.currentTimeMillis() - (Long) hit[0] < CACHE_MS) return (JsonNode) hit[1];
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15))
                    .header("User-Agent", "QuizFactory/1.0 (test assignment prototype)")
                    .header("Accept", "application/json").GET().build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            for (int attempt = 1; resp.statusCode() == 429 && attempt <= 4; attempt++) {
                Thread.sleep(700L * attempt); // лимиты Wikimedia: ждём и повторяем
                resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            }
            if (resp.statusCode() == 404) return null;
            if (resp.statusCode() != 200)
                throw new ApiException(502, stage, "Источник ответил HTTP " + resp.statusCode() + ": " + url);
            JsonNode node = mapper.readTree(resp.body());
            cache.put(url, new Object[] {System.currentTimeMillis(), node});
            return node;
        } catch (ApiException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(502, stage, "Запрос прерван");
        } catch (Exception e) {
            throw new ApiException(502, stage, "Не удалось загрузить данные источника: " + e.getMessage());
        }
    }

    /** Проверка доступности медиа: HEAD (при отказе — GET с Range). */
    public boolean mediaReachable(String url) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10))
                    .header("User-Agent", "QuizFactory/1.0 (test assignment prototype)")
                    .method("HEAD", HttpRequest.BodyPublishers.noBody()).build();
            int code = http.send(req, HttpResponse.BodyHandlers.discarding()).statusCode();
            return code >= 200 && code < 300;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            return false;
        }
    }
}
