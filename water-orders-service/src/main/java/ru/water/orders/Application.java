package ru.water.orders;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@SpringBootApplication
public class Application {
    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}

@RestController
@RequestMapping("/water-orders")
class OrdersController {
    private static final Logger LOG = LoggerFactory.getLogger(OrdersController.class);
    private static final String VERSION = "water-orders:list:version";
    private static final String COLUMNS = "id, subscriber_id AS \"subscriberId\", address, "
            + "bottle_size AS \"bottleSize\", bottles, delivered";
    private final JdbcClient db;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final RestClient subscribers;
    private final RestClient notify;

    OrdersController(JdbcClient db, StringRedisTemplate redis, ObjectMapper json,
                     RestClient.Builder client, @Value("${SUBSCRIBERS_URL}") String subscribersUrl,
                     @Value("${NOTIFY_URL}") String notifyUrl) {
        this.db = db;
        this.redis = redis;
        this.json = json;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(3));
        subscribers = client.clone().requestFactory(factory).baseUrl(subscribersUrl).build();
        notify = client.clone().requestFactory(factory).baseUrl(notifyUrl).build();
    }

    record Order(long id, long subscriberId, String address, BigDecimal bottleSize, int bottles, boolean delivered) {}
    record Input(@NotNull @Positive Long subscriberId, @NotBlank @Size(max = 250) String address,
                 @NotNull @DecimalMin("0.01") @Digits(integer = 3, fraction = 2) BigDecimal bottleSize,
                 @NotNull @Min(1) @Max(1000) Integer bottles, Boolean delivered) {}
    record Notice(long orderId, long subscriberId) {}

    @GetMapping
    ResponseEntity<List<Order>> list() throws JsonProcessingException {
        var values = redis.opsForValue();
        String generation = values.get(VERSION);
        String key = "water-orders:list:" + (generation == null ? "0" : generation);
        String payload = values.get(key);
        if (payload != null) {
            List<Order> orders = json.readValue(payload, new TypeReference<>() {});
            return ResponseEntity.ok().header("X-Cache", "HIT").body(orders);
        }
        var orders = db.sql("SELECT " + COLUMNS + " FROM water_orders ORDER BY id")
                .query(Order.class).list();
        values.set(key, json.writeValueAsString(orders), Duration.ofSeconds(30));
        return ResponseEntity.ok().header("X-Cache", "MISS").body(orders);
    }

    @GetMapping("/{id}")
    Order get(@PathVariable long id) {
        return db.sql("SELECT " + COLUMNS + " FROM water_orders WHERE id = :id")
                .param("id", id).query(Order.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @PostMapping
    ResponseEntity<Order> create(@Valid @RequestBody Input input) {
        ensureSubscriber(input.subscriberId());
        Order order;
        try {
            order = bind(db.sql("INSERT INTO water_orders(subscriber_id,address,bottle_size,bottles,delivered) "
                    + "VALUES (:subscriber,:address,:size,:bottles,:delivered) RETURNING " + COLUMNS), input)
                    .query(Order.class).single();
        } catch (DataIntegrityViolationException failure) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Subscriber changed during order creation");
        }
        invalidate();
        try {
            notify.post().uri("/notifications").body(new Notice(order.id(), order.subscriberId()))
                    .retrieve().toBodilessEntity();
        } catch (RestClientException failure) {
            LOG.warn("Order {} stored; notification failed ({})", order.id(), failure.getClass().getSimpleName());
        }
        return ResponseEntity.created(URI.create("/api/water-orders/" + order.id())).body(order);
    }

    @PutMapping("/{id}")
    Order update(@PathVariable long id, @Valid @RequestBody Input input) {
        ensureSubscriber(input.subscriberId());
        try {
            var order = bind(db.sql("UPDATE water_orders SET subscriber_id=:subscriber,address=:address,"
                    + "bottle_size=:size,bottles=:bottles,delivered=:delivered WHERE id=:id RETURNING "
                    + COLUMNS), input).param("id", id).query(Order.class).optional()
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
            invalidate();
            return order;
        } catch (DataIntegrityViolationException failure) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Subscriber changed during order update");
        }
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable long id) {
        if (db.sql("DELETE FROM water_orders WHERE id = :id").param("id", id).update() == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        invalidate();
    }

    private JdbcClient.StatementSpec bind(JdbcClient.StatementSpec statement, Input input) {
        return statement.param("subscriber", input.subscriberId()).param("address", input.address().strip())
                .param("size", input.bottleSize()).param("bottles", input.bottles())
                .param("delivered", Boolean.TRUE.equals(input.delivered()));
    }

    private void ensureSubscriber(long id) {
        try {
            subscribers.get().uri("/subscribers/{id}", id).retrieve().toBodilessEntity();
        } catch (HttpClientErrorException.NotFound failure) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Subscriber does not exist");
        } catch (RestClientException failure) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Subscribers service unavailable");
        }
    }

    private void invalidate() {
        redis.opsForValue().increment(VERSION);
    }
}
