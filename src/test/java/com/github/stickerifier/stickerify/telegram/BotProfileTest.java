package com.github.stickerifier.stickerify.telegram;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.stickerifier.stickerify.billing.Monetization;
import org.junit.jupiter.api.Test;

class BotProfileTest {

	@Test
	void textsFitTelegramLimits() {
		assertTrue(BotProfile.DEFAULT_NAME.length() <= 64);
		assertTrue(BotProfile.SHORT_DESCRIPTION.length() <= 120);
		assertTrue(BotProfile.description(new Monetization.Config(999, 100, 30, null, "@support")).length() <= 512);
	}

	@Test
	void commandsAreValid() {
		for (var command : BotProfile.COMMANDS) {
			var json = command.toString();
			assertFalse(json.isBlank());
		}
	}

	@Test
	void descriptionShowsTheFreeLimitOnlyWhenSet() {
		assertTrue(BotProfile.description(new Monetization.Config(5, 100, 30, null, "@support")).contains("Free: 5 stickers a day"));
		assertFalse(BotProfile.description(new Monetization.Config(0, 100, 30, null, "@support")).contains("Free:"));
	}
}
