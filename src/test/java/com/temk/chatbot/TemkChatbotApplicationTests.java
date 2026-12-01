package com.temk.chatbot;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {"spring.ai.deepseek.api-key=test-key",
		"chatbot.cost-guard.origin-salt=test-origin-salt"})
class TemkChatbotApplicationTests {

	@Test
	void contextLoads() {
	}

}
