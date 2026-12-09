package dev.quizfactory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.bind.annotation.RestController;

import dev.quizfactory.Models.ApiException;
import dev.quizfactory.Models.Quiz;
import dev.quizfactory.Models.Topic;

@RestController
@RequestMapping("/api")
public class ApiController {
    private final TopicService topics;
    private final QuizService quizzes;
    private final ArticleLoader loader;
    private final Store store;

    public ApiController(TopicService topics, QuizService quizzes, ArticleLoader loader, Store store) {
        this.topics = topics;
        this.quizzes = quizzes;
        this.loader = loader;
        this.store = store;
    }

    @GetMapping("/topics")
    List<Topic> topics(@RequestParam(defaultValue = "false") boolean refresh) { return topics.topics(refresh); }

    @GetMapping("/topics/materials")
    ArticleLoader.Article materials(@RequestParam String title) { return loader.load(topics.find(title).title); }

    @PostMapping("/topics/generate")
    ResponseEntity<QuizService.Generation> generate(@RequestParam String title, @RequestParam(required = false) String fail) {
        return ResponseEntity.ok(quizzes.generate(title, fail));
    }

    @GetMapping("/quizzes")
    List<Quiz> quizzes(@RequestParam(required = false) String topic) { return quizzes.quizzes(topic); }

    @GetMapping("/quizzes/{id}")
    Quiz quiz(@PathVariable String id) { return quizzes.quiz(id); }

    @PatchMapping("/quizzes/{id}/questions/{qid}")
    Quiz edit(@PathVariable String id, @PathVariable String qid, @RequestBody QuizService.Edit edit) {
        return quizzes.editQuestion(id, qid, edit);
    }

    @DeleteMapping("/quizzes/{id}/questions/{qid}")
    Quiz delete(@PathVariable String id, @PathVariable String qid) { return quizzes.deleteQuestion(id, qid); }

    @PostMapping("/quizzes/{id}/retry-media")
    Quiz retryMedia(@PathVariable String id) { return quizzes.retryMedia(id); }

    @PostMapping("/quizzes/{id}/attempts")
    QuizService.Next start(@PathVariable String id) { return quizzes.start(id); }

    @GetMapping("/attempts/{id}/next")
    QuizService.Next next(@PathVariable String id) { return quizzes.next(id); }

    public record AnswerReq(String questionId, int choice) {}

    @PostMapping("/attempts/{id}/answer")
    QuizService.Verdict answer(@PathVariable String id, @RequestBody AnswerReq req) {
        return quizzes.answer(id, req.questionId(), req.choice());
    }

    @GetMapping("/attempts/{id}/result")
    QuizService.Result result(@PathVariable String id) { return quizzes.result(id); }

    @GetMapping("/adaptation")
    Map<String, Object> adaptation() { return quizzes.adaptation(); }

    @PostMapping("/adaptation/reset")
    Map<String, Object> reset() {
        store.resetAdaptation();
        return quizzes.adaptation();
    }

    @RestControllerAdvice
    static class Errors {
        @ExceptionHandler(ApiException.class)
        ResponseEntity<Map<String, Object>> api(ApiException e) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("error", e.getMessage());
            body.put("stage", e.stage);
            body.put("stages", e.stages);
            return ResponseEntity.status(e.status).body(body);
        }
    }
}
