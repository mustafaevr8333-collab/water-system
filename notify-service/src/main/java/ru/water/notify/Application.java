package ru.water.notify;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@SpringBootApplication
public class Application {
    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}

@RestController
@RequestMapping("/notifications")
class NotifyController {
    private static final Logger LOG = LoggerFactory.getLogger(NotifyController.class);

    record Notice(@NotNull @Positive Long orderId, @NotNull @Positive Long subscriberId) {}

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    void receive(@Valid @RequestBody Notice notice) {
        LOG.info("WATER_ORDER_CREATED orderId={} subscriberId={}", notice.orderId(), notice.subscriberId());
    }
}
