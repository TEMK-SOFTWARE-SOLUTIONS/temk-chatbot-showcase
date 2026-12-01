package com.temk.chatbot;

import org.springframework.boot.SpringApplication;

public class TestTemkChatbotApplication {

	public static void main(String[] args) {
		SpringApplication.from(TemkChatbotApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
