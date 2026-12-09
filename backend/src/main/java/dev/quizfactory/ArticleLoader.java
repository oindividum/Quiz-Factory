package dev.quizfactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import dev.quizfactory.Models.ApiException;
import tools.jackson.databind.JsonNode;

/** Загружает материалы статьи: предложения (с постоянной ссылкой на ревизию) и связанные страницы с описанием/картинкой. */
@Component
public class ArticleLoader {
    public static class Page {
        public String title, description, thumb, fileUrl, url;
    }

    public static class Article {
        public String title, url, permalink;
        public List<String> sentences = new ArrayList<>();
        public List<Page> pages = new ArrayList<>();
    }

    private static final Pattern SPLIT = Pattern.compile("(?<=[.!?])\\s+(?=[А-ЯЁA-Z«\"])");
    private final WikiClient wiki;

    public ArticleLoader(WikiClient wiki) { this.wiki = wiki; }

    public Article load(String topic) {
        String t = WikiClient.enc(topic);
        JsonNode q = wiki.get("materials", wiki.wikiHost() + "/w/api.php?action=query&format=json&formatversion=2&redirects=1"
                + "&prop=extracts%7Crevisions&explaintext=1&exsectionformat=plain&rvprop=ids&titles=" + t);
        JsonNode page = q == null ? null : q.path("query").path("pages").path(0);
        if (page == null || page.path("missing").asBoolean(false) || page.path("extract").isMissingNode())
            throw new ApiException(502, "materials", "Статья «" + topic + "» не найдена в источнике");
        Article a = new Article();
        a.title = page.path("title").asString(topic);
        a.url = wiki.articleUrl(a.title);
        a.permalink = wiki.wikiHost() + "/w/index.php?title=" + WikiClient.enc(a.title.replace(' ', '_'))
                + "&oldid=" + page.path("revisions").path(0).path("revid").asLong();
        String text = page.path("extract").asString("");
        a.sentences = sentences(text.length() > 6000 ? text.substring(0, 6000) : text);

        JsonNode l = wiki.get("materials", wiki.wikiHost() + "/w/api.php?action=query&format=json&formatversion=2"
                + "&prop=links&plnamespace=0&pllimit=500&titles=" + WikiClient.enc(a.title));
        List<String> linked = new ArrayList<>();
        String joined = String.join(" ", a.sentences);
        for (JsonNode n : l == null ? List.<JsonNode>of() : l.path("query").path("pages").path(0).path("links")) {
            String lt = n.path("title").asString("");
            if (lt.length() >= 3 && !lt.equals(a.title) && joined.contains(lt) && !linked.contains(lt)) linked.add(lt);
        }
        if (linked.size() > 50) linked = linked.subList(0, 50);
        if (!linked.isEmpty()) a.pages = pages(linked);
        return a;
    }

    private List<Page> pages(List<String> titles) {
        Map<String, Page> byTitle = new LinkedHashMap<>();
        JsonNode r = wiki.get("materials", wiki.wikiHost() + "/w/api.php?action=query&format=json&formatversion=2&redirects=1"
                + "&prop=pageimages%7Cdescription&piprop=thumbnail%7Cname&pithumbsize=500&pilimit=50&titles="
                + WikiClient.enc(String.join("|", titles)));
        if (r == null) return List.of();
        for (JsonNode p : r.path("query").path("pages")) {
            if (p.path("missing").asBoolean(false)) continue;
            Page pg = new Page();
            pg.title = p.path("title").asString();
            pg.description = p.path("description").asString(null);
            pg.thumb = p.path("thumbnail").path("source").asString(null);
            pg.fileUrl = p.has("pageimage") ? wiki.wikiHost() + "/wiki/File:" + WikiClient.enc(p.path("pageimage").asString()) : null;
            pg.url = wiki.articleUrl(pg.title);
            byTitle.put(pg.title, pg);
        }
        return new ArrayList<>(byTitle.values());
    }

    static List<String> sentences(String text) {
        List<String> out = new ArrayList<>();
        for (String line : text.split("\n")) {
            line = line.replaceAll("\\[\\d+]", "").replaceAll("\\s*\\([^)]*\\)", "").replaceAll("\\s+", " ").trim();
            if (line.length() < 60) continue; // заголовки секций и обрывки
            for (String s : SPLIT.split(line)) {
                s = s.trim();
                Matcher m = Pattern.compile("[.!?]$").matcher(s);
                if (s.length() >= 50 && s.length() <= 260 && m.find()) out.add(s);
            }
        }
        return out;
    }
}
