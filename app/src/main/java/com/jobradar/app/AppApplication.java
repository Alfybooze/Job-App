package com.jobradar.app;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableAsync
@ConfigurationPropertiesScan
public class AppApplication {

	public static void main(String[] args) {
		// Some company sites send an incomplete certificate chain. Browsers fetch the missing certificate
		// from the address in the site's certificate; this lets Java do the same, so those pages load.
		System.setProperty("com.sun.security.enableAIAcaIssuers", "true");
		SpringApplication.run(AppApplication.class, args);
	}

}
