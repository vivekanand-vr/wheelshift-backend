package com.wheelshiftpro;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.util.TimeZone;

@SpringBootApplication
public class WheelShiftProApplication {

	public static void main(String[] args) {
		// All LocalDateTime values in the system are UTC (see UtcDateTimeJacksonConfig). Pin the JVM
		// zone so LocalDateTime.now(), schedulers and JDBC agree regardless of the host's zone.
		TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
		SpringApplication.run(WheelShiftProApplication.class, args);
	}

}
