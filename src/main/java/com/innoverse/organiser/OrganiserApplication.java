package com.innoverse.organiser;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring Boot entry point for the AI Organiser backend.
 *
 * <p>Starts the embedded web server and scans this package for controllers,
 * services, and the file-backed note store.
 */
@SpringBootApplication
public class OrganiserApplication {

	public static void main(String[] args) {
		SpringApplication.run(OrganiserApplication.class, args);
	}

}
