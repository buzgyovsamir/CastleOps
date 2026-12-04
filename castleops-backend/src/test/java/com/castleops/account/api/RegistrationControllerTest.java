package com.castleops.account.api;

import com.castleops.account.RegistrationService;
import com.castleops.account.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
public class RegistrationControllerTest {
    @Autowired
    RegistrationService registrationService;
    @Autowired
    UserRepository userRepository;
    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private ResultActions register(String username, String password) throws Exception {
        String body = """
            {"username": "%s", "password": "%s"}
            """.formatted(username, password);

        return mockMvc.perform(post("/api/auth/register")
                        .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    @Test
    void shouldReturnCreatedWithPublicAccountDetails() throws Exception {
        register("ApiRegistrationTest", "castleops test password")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isString())
                .andExpect(jsonPath("$.username").value("ApiRegistrationTest"))
                .andExpect(jsonPath("$.password").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.passwordHash").doesNotHaveJsonPath());
    }

    @Test
    void shouldReturnConflictWhenUsernameDiffersOnlyByCase() throws Exception {
        register("ApiDuplicateTest", "castleops test password")
                .andExpect(status().isCreated());

        register("apiduplicatetest", "another test password")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Username is already taken."));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void shouldCreateOnlyOneAccountWhenRegistrationsRunConcurrently() throws Exception {
        String username = UUID.randomUUID().toString().replace("-", "");
        String upperUsername = username.toUpperCase(Locale.ROOT);
        String lowerUsername = username.toLowerCase(Locale.ROOT);
        var startBarrier = new CyclicBarrier(2);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var firstResponse = executor.submit(
                    () -> registerAtBarrier(upperUsername, startBarrier)
            );
            var secondResponse = executor.submit(
                    () -> registerAtBarrier(lowerUsername, startBarrier)
            );

            int firstStatus = firstResponse.get(15, TimeUnit.SECONDS);
            int secondStatus = secondResponse.get(15, TimeUnit.SECONDS);

            assertThat(new int[]{firstStatus, secondStatus})
                    .containsExactlyInAnyOrder(201, 409);

            Long accountCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM users WHERE LOWER(username) = LOWER(?)",
                    Long.class,
                    username
            );

            assertThat(accountCount).isEqualTo(1L);
        } finally {
            jdbcTemplate.update(
                    "DELETE FROM users WHERE LOWER(username) = LOWER(?)",
                    username
            );
        }
    }

    private int registerAtBarrier(String username, CyclicBarrier startBarrier)
            throws Exception {
        startBarrier.await(5, TimeUnit.SECONDS);

        return register(username, "castleops test password")
                .andReturn()
                .getResponse()
                .getStatus();
    }

    @Test
    void shouldReturnBadRequestForShortPassword() throws Exception {
        register("ApiShortPasswordTest", "short")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail")
                        .value("Password must contain at least 12 characters."));
    }
}
