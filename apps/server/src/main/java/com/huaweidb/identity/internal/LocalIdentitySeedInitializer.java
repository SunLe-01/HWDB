package com.huaweidb.identity.internal;

import com.huaweidb.config.HuaweiDbProperties;
import com.huaweidb.config.security.SecretValue;
import java.util.Map;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(
        prefix = "huaweidb.identity",
        name = "local-login-enabled",
        havingValue = "true")
class LocalIdentitySeedInitializer implements ApplicationRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final HuaweiDbProperties properties;

    LocalIdentitySeedInitializer(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            HuaweiDbProperties properties) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments ignored) {
        HuaweiDbProperties.IdentitySettings identity = properties.identity();
        Map<String, SecretValue> seeds =
                Map.of(
                        "usr-east-analyst", identity.eastAnalystPassword(),
                        "usr-south-manager", identity.southManagerPassword(),
                        "usr-data-admin", identity.dataAdminPassword());
        seeds.forEach(this::initializeIfAbsent);
    }

    private void initializeIfAbsent(String userId, SecretValue password) {
        UserEntity user = userRepository.findById(userId).orElseThrow();
        if (user.passwordHash() == null) {
            user.initializePasswordHash(passwordEncoder.encode(password.reveal()));
        }
    }
}
