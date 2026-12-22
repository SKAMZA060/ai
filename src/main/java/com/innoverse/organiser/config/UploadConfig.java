package com.innoverse.organiser.config;

import org.springframework.boot.servlet.MultipartConfigFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.unit.DataSize;

import jakarta.servlet.MultipartConfigElement;

/**
 * Raises the multipart upload limits for audio transcription.
 *
 * <p>Spring Boot's default multipart file limit is 1 MB, which is too small for
 * voice-note recordings. OpenAI's audio transcription endpoint accepts files up
 * to 25 MB, so the servlet multipart config is raised to match.
 */
@Configuration
public class UploadConfig {

	@Bean
	public MultipartConfigElement multipartConfigElement() {
		MultipartConfigFactory factory = new MultipartConfigFactory();
		factory.setMaxFileSize(DataSize.ofMegabytes(25));
		factory.setMaxRequestSize(DataSize.ofMegabytes(26));
		return factory.createMultipartConfig();
	}
}
