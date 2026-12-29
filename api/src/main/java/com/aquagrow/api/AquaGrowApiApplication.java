package com.aquagrow.api;

import com.aquagrow.api.modules.ModuleLauncher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@Slf4j
public class AquaGrowApiApplication {

	public static void main(String[] args) {
		try {
			ModuleLauncher.start(System.getenv("AQUAGROW_MODULES"));
			// Last, so that the pod is ready only once every module is up
			SpringApplication.run(AquaGrowApiApplication.class, args);
		} catch (Throwable e) {
			log.error("The start failed", e);
			// The web servers that did start would otherwise keep a half-working process alive
			System.exit(1);
		}
	}

}
