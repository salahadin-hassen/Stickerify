package com.github.stickerifier.stickerify.telegram;

import com.github.stickerifier.stickerify.billing.Monetization;
import com.pengrad.telegrambot.model.BotCommand;

/**
 * The public profile of the bot: name, bio, description and command menu shown by Telegram.
 * They are applied by the bot itself at startup, so changing them only needs a new deploy.
 */
public final class BotProfile {

	public static final String DEFAULT_NAME = "StickerSnap • Sticker Maker";

	/**
	 * The bio shown on the bot's profile and in shared links, at most 120 characters.
	 */
	public static final String SHORT_DESCRIPTION = "Turn photos, videos & GIFs into Telegram stickers in seconds. Your own sticker pack, made automatically ✨";

	public static final BotCommand[] COMMANDS = {
			new BotCommand("start", "Start making stickers"),
			new BotCommand("premium", "Unlimited stickers, no ads"),
			new BotCommand("supported", "Supported file types"),
			new BotCommand("help", "How it works"),
			new BotCommand("terms", "Terms of service"),
			new BotCommand("privacy", "Privacy policy"),
			new BotCommand("paysupport", "Help with payments"),
			new BotCommand("myid", "Show your Telegram ID")
	};

	/**
	 * The text shown in an empty chat with the bot, under "What can this bot do?", at most 512 characters.
	 *
	 * @param config the current plan settings, to show the real free limit
	 * @return the description
	 */
	public static String description(Monetization.Config config) {
		var plans = config.freeDailyLimit() > 0
				? "\n\nFree: " + config.freeDailyLimit() + " stickers a day. Premium: unlimited stickers, no ads."
				: "";

		return """
				StickerSnap makes Telegram stickers from your photos, videos and GIFs.

				📸 Send a photo, video, GIF or sticker
				✨ Get it back as a ready-to-use sticker
				📦 It goes straight into your own sticker pack: tap Add Stickers once and every new sticker shows up there"""
				+ plans
				+ "\n\nTap Start and send your first picture!";
	}

	private BotProfile() {
		throw new UnsupportedOperationException();
	}
}
