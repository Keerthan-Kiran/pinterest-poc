package com.bloomsocial.pinterest;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point for the standalone Pinterest connect-and-post POC.
 *
 * <p>Runs on port 8081 so it can sit alongside the real BloomSocial backend during testing.
 * Everything below {@code com.bloomsocial.pinterest} is written to be lifted into the main
 * backend unchanged apart from the two seams called out in
 * {@code docs/ARCHITECTURE_NOTES.md}: the token store and the caller identity.
 */
@SpringBootApplication
public class PinterestPocApplication {

    public static void main(String[] args) {
        SpringApplication.run(PinterestPocApplication.class, args);
    }
}
