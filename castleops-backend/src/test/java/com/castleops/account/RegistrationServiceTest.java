package com.castleops.account;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;


import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Locale;
import java.util.UUID;

@SpringBootTest
@Transactional
public class RegistrationServiceTest {
    @Autowired
    RegistrationService registrationService;
    @Autowired
    UserRepository userRepository;
    @Autowired
    PasswordEncoder passwordEncoder;


    @Test
    void shouldRegisterUserWithHashedPassword() {
        String username = uniqueUsername();
        String password = "castleops test password";

        RegisteredUser registered = registrationService.register("  " + username + "  ", password);

        UserAccount stored = userRepository
                .findByLoginName(username.toLowerCase(Locale.ROOT))
                .orElseThrow();

        assertThat(registered.id()).isEqualTo(stored.getId());
        assertThat(registered.username()).isEqualTo(username);
        assertThat(stored.getPasswordHash()).isNotEqualTo(password);
        assertThat(passwordEncoder.matches(password, stored.getPasswordHash())).isTrue();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void shouldRejectPasswordAboveBcryptByteLimit() {
        String username = uniqueUsername();
        String password = "я".repeat(37);

        assertThatThrownBy(() -> registrationService.register(username, password))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("72");

        assertThat(userRepository.findByLoginName(username)).isEmpty();
    }

    private static String uniqueUsername() {
        return "T" + UUID.randomUUID().toString().replace("-", "").substring(0, 31);
    }
}
