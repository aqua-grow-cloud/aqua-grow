package com.aquagrow.api;

import com.aquagrow.api.modules.ModuleLauncher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.List;

@SpringBootApplication
@Slf4j
public class AquaGrowApiApplication {

	public static void main(String[] args) {
		try {
			List<ConfigurableApplicationContext> modules = ModuleLauncher.start(System.getenv("AQUAGROW_MODULES"));
			SpringApplication farm = new SpringApplication(AquaGrowApiApplication.class);
			ModuleLauncher.handOver(modules, farm);
			// Last, so that the pod is ready only once every module is up. Finance's income is connected after that
			ModuleLauncher.connect(modules, farm.run(args));
		} catch (Throwable e) {
			log.error("The start failed", e);
			// The web servers that did start would otherwise keep a half-working process alive
			System.exit(1);
		}
	}

}
