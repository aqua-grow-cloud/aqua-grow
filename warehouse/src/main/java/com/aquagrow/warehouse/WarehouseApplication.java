package com.aquagrow.warehouse;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.util.Arrays;
import java.util.stream.Stream;

@SpringBootApplication
public class WarehouseApplication {

    public static void main(String[] args) {
        // Its settings are in a folder of its own, so that they are not mixed up with the api's in one process
        String[] withSettings = Stream
                .concat(Stream.of("--spring.config.location=classpath:/warehouse/"), Arrays.stream(args))
                .toArray(String[]::new);
        SpringApplication.run(WarehouseApplication.class, withSettings);
    }
}
