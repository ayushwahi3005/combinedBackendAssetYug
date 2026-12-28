
package com.quantumai.customer;

import com.google.auth.oauth2.GoogleCredentials;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableAsync
@EnableScheduling
@SpringBootApplication
@Slf4j
public class CustomerApplication {

    public static void main(String[] args) {

        var context = SpringApplication.run(CustomerApplication.class, args);

        Environment environment = context.getEnvironment();

        try {
            FirebaseOptions options =
                new FirebaseOptions.Builder()
                    .setCredentials(
                        GoogleCredentials.fromStream(firebaseCredentials()))
                    .setDatabaseUrl("https://upkeep-22aee.firebaseio.com")
                    .build();

            if (FirebaseApp.getApps().isEmpty()) {
                FirebaseApp.initializeApp(options);
                log.info("Firebase initialized successfully.");
            }

            String username = environment.getProperty("spring.mail.username");
            String password = environment.getProperty("spring.mail.password");

            log.info(
                "SMTP config loaded: usernamePresent={}, passwordPresent={}",
                username != null && !username.isBlank(),
                password != null && !password.isBlank()
            );

        } catch (IOException e) {
            log.error("Firebase initialization failed.", e);
        }
    }

    private static InputStream firebaseCredentials() throws IOException {

        String json = System.getenv("FIREBASE_SERVICE_ACCOUNT");

        if (json != null && !json.isBlank()) {
            log.info("FIREBASE_SERVICE_ACCOUNT found.");
            return new ByteArrayInputStream(
                json.getBytes(StandardCharsets.UTF_8)
            );
        }

        log.warn(
            "FIREBASE_SERVICE_ACCOUNT not found. Loading upkeep.json from classpath."
        );

        return new ClassPathResource("upkeep.json").getInputStream();
    }
}
