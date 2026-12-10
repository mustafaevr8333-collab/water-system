package ru.water.subscribers;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.List;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@SpringBootApplication
public class Application {
    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}

@RestController
@RequestMapping("/subscribers")
class SubscribersController {
    private static final String COLUMNS = "id, full_name AS \"fullName\", phone";
    private final JdbcClient db;

    SubscribersController(JdbcClient db) {
        this.db = db;
    }

    record Subscriber(long id, String fullName, String phone) {}
    record Input(@NotBlank @Size(max = 120) String fullName,
                 @NotBlank @Pattern(regexp = "[+0-9 ()-]{5,32}") String phone) {}

    @GetMapping
    List<Subscriber> list() {
        return db.sql("SELECT " + COLUMNS + " FROM subscribers ORDER BY id")
                .query(Subscriber.class).list();
    }

    @GetMapping("/{id}")
    Subscriber get(@PathVariable long id) {
        return db.sql("SELECT " + COLUMNS + " FROM subscribers WHERE id = :id")
                .param("id", id).query(Subscriber.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @PostMapping
    ResponseEntity<Subscriber> create(@Valid @RequestBody Input input) {
        Subscriber subscriber = db.sql("INSERT INTO subscribers(full_name, phone) "
                        + "VALUES (:name, :phone) RETURNING " + COLUMNS)
                .param("name", input.fullName().strip()).param("phone", input.phone().strip())
                .query(Subscriber.class).single();
        return ResponseEntity.created(URI.create("/api/subscribers/" + subscriber.id())).body(subscriber);
    }

    @PutMapping("/{id}")
    Subscriber update(@PathVariable long id, @Valid @RequestBody Input input) {
        return db.sql("UPDATE subscribers SET full_name = :name, phone = :phone "
                        + "WHERE id = :id RETURNING " + COLUMNS)
                .param("name", input.fullName().strip()).param("phone", input.phone().strip())
                .param("id", id).query(Subscriber.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable long id) {
        try {
            if (db.sql("DELETE FROM subscribers WHERE id = :id").param("id", id).update() == 0) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
        } catch (DataIntegrityViolationException failure) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Subscriber has active records");
        }
    }
}
