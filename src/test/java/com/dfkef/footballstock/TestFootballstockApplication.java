package com.dfkef.footballstock;

import org.springframework.boot.SpringApplication;

public class TestFootballstockApplication {

	public static void main(String[] args) {
		SpringApplication.from(FootballstockApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
