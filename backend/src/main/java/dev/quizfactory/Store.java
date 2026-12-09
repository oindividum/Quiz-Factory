package dev.quizfactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import dev.quizfactory.Models.State;
import jakarta.annotation.PostConstruct;
import tools.jackson.databind.json.JsonMapper;

/** Единственное хранилище состояния: квизы, прохождения и параметры адаптации в одном JSON-файле. */
@Component
public class Store {
    private final JsonMapper mapper;
    private final Path file;
    private State state = new State();

    public Store(JsonMapper mapper, @Value("${quiz.data-file:data/state.json}") String file) {
        this.mapper = mapper;
        this.file = Path.of(file);
    }

    @PostConstruct
    void load() {
        try {
            if (Files.exists(file)) state = mapper.readValue(Files.readString(file), State.class);
        } catch (Exception e) {
            System.err.println("Не удалось прочитать " + file + ", начинаем с пустого состояния: " + e);
        }
    }

    public synchronized State state() { return state; }

    public synchronized void save() {
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            Files.writeString(file, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(state));
        } catch (IOException e) {
            throw new Models.ApiException(500, "save", "Не удалось сохранить состояние: " + e.getMessage());
        }
    }

    public synchronized void resetAdaptation() {
        state.adaptation = new Models.Adaptation();
        state.adaptation.log.add(now() + " Параметры адаптации сброшены к начальным");
        // накопленная статистика по вопросам — тоже сигнал адаптации
        state.quizzes.forEach(q -> q.questions.forEach(x -> { x.answered = 0; x.correctAnswers = 0; }));
        save();
    }

    public static String now() { return java.time.OffsetDateTime.now().withNano(0).toString(); }
}
