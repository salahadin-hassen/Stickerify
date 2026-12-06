package com.github.stickerifier.stickerify.bot;

import com.github.stickerifier.stickerify.billing.Monetization;
import com.github.stickerifier.stickerify.billing.Monetization.Setting;
import com.github.stickerifier.stickerify.exception.TelegramApiException;
import com.github.stickerifier.stickerify.logger.StructuredLogger;
import com.github.stickerifier.stickerify.store.Store.PremiumInfo;
import com.github.stickerifier.stickerify.store.Store.UserInfo;
import com.pengrad.telegrambot.model.CallbackQuery;
import com.pengrad.telegrambot.model.LinkPreviewOptions;
import com.pengrad.telegrambot.model.Message;
import com.pengrad.telegrambot.model.request.InlineKeyboardButton;
import com.pengrad.telegrambot.model.request.InlineKeyboardMarkup;
import com.pengrad.telegrambot.model.request.ParseMode;
import com.pengrad.telegrambot.request.AnswerCallbackQuery;
import com.pengrad.telegrambot.request.EditMessageText;
import com.pengrad.telegrambot.request.SendMessage;
import org.jspecify.annotations.Nullable;
import org.slf4j.event.Level;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * The owner's control panel inside Telegram: stats, users, Premium, sales and settings, plus commands to act on them.
 * Only users listed in {@code ADMIN_IDS} can use it; everyone else gets no answer to these commands.
 */
final class AdminPanel {

	static final String CALLBACK_PREFIX = "admin:";

	private static final StructuredLogger LOGGER = new StructuredLogger(AdminPanel.class);
	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).withZone(ZoneOffset.UTC);
	private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.ENGLISH).withZone(ZoneOffset.UTC);
	private static final Duration BROADCAST_PAUSE = Duration.ofMillis(40);

	private final Stickerify bot;
	private final Monetization monetization;

	AdminPanel(Stickerify bot) {
		this.bot = bot;
		this.monetization = bot.monetization();
	}

	boolean isAdmin(@Nullable Long userId) {
		return userId != null && monetization.config().adminIds().contains(Long.toString(userId));
	}

	static boolean isAdminCommand(@Nullable String text) {
		if (text == null) {
			return false;
		}

		var command = command(text);
		return switch (command) {
			case "/admin", "/grant", "/revoke", "/user", "/set", "/broadcast" -> true;
			default -> false;
		};
	}

	/**
	 * Handles an admin command sent by an admin.
	 */
	void onCommand(Message message) {
		var text = message.text();
		var chatId = message.chat().id();
		var arguments = text.strip().split("\\s+", 3);

		try {
			switch (command(text)) {
				case "/admin" -> send(chatId, home(), keyboard());
				case "/grant" -> grant(chatId, arguments);
				case "/revoke" -> revoke(chatId, arguments);
				case "/user" -> user(chatId, arguments);
				case "/set" -> set(chatId, arguments);
				case "/broadcast" -> broadcast(chatId, text);
				default -> send(chatId, commands(), keyboard());
			}
		} catch (RuntimeException e) {
			LOGGER.at(Level.ERROR).setCause(e).log("Admin command failed");
			send(chatId, "⚠️ Something went wrong: " + escape(String.valueOf(e.getMessage())), null);
		}
	}

	/**
	 * Handles a tap on one of the dashboard buttons.
	 */
	void onCallback(CallbackQuery query) {
		var message = query.maybeInaccessibleMessage();
		try {
			bot.execute(new AnswerCallbackQuery(query.id()));
			if (message == null) {
				return;
			}

			var text = switch (query.data().substring(CALLBACK_PREFIX.length())) {
				case "stats" -> stats();
				case "users" -> users();
				case "premium" -> premium();
				case "sales" -> sales();
				case "settings" -> settings();
				case "help" -> commands();
				default -> home();
			};

			bot.execute(new EditMessageText(message.chat().id(), message.messageId(), text)
					.parseMode(ParseMode.HTML)
					.linkPreviewOptions(new LinkPreviewOptions().isDisabled(true))
					.replyMarkup(keyboard()));
		} catch (TelegramApiException e) {
			// "message is not modified" when tapping the same section twice: nothing to do
			if (!String.valueOf(e.getDescription()).contains("not modified")) {
				LOGGER.at(Level.WARN).setCause(e).log("Unable to update the admin panel");
			}
		} catch (RuntimeException e) {
			LOGGER.at(Level.ERROR).setCause(e).log("Admin panel failed");
		}
	}

	private String home() {
		return "<b>StickerSnap admin</b>\n\n" + stats().lines().skip(2).reduce((a, b) -> a + "\n" + b).orElse("")
				+ "\n\nPick a section below, or tap <b>Commands</b> to see what you can change.";
	}

	private String stats() {
		var stats = monetization.store().stats(today(), monetization.now());
		return """
				<b>📊 Stats</b>

				👥 Users: <b>%d</b> (+%d today, +%d this week)
				🔥 Active: %d today · %d this week
				🖼 Stickers: %d today · %d this week · %d total
				⭐ Premium: %d paid · %d lifetime
				💰 Revenue: <b>%d Stars</b> total · %d in the last 30 days
				🧾 Payments: %d · Refunds: %d""".formatted(
				stats.users(), stats.newToday(), stats.newWeek(),
				stats.activeToday(), stats.activeWeek(),
				stats.stickersToday(), stats.stickersWeek(), stats.stickersTotal(),
				stats.premiumActive(), stats.premiumLifetime(),
				stats.starsTotal(), stats.starsMonth(),
				stats.payments(), stats.refunds());
	}

	private String users() {
		var users = monetization.store().recentUsers(15);
		if (users.isEmpty()) {
			return "<b>👥 Recent users</b>\n\nNo users yet.";
		}

		var text = new StringBuilder("<b>👥 Recent users</b>\n\n");
		for (var user : users) {
			text.append(userLine(user)).append('\n');
		}
		return text.append("\nUse <code>/user ID</code> for details.").toString();
	}

	private String premium() {
		var premium = monetization.store().premiumUsers(monetization.now());
		var fromEnvironment = monetization.config().lifetimeUsers();
		if (premium.isEmpty() && fromEnvironment.isEmpty()) {
			return "<b>⭐ Premium users</b>\n\nNobody has Premium yet.";
		}

		var text = new StringBuilder("<b>⭐ Premium users</b>\n\n");
		for (var user : premium) {
			text.append(premiumLine(user)).append('\n');
		}
		for (var id : fromEnvironment) {
			text.append("<code>").append(id).append("</code> · lifetime (PREMIUM_USERS)\n");
		}
		return text.toString();
	}

	private String sales() {
		var payments = monetization.store().recentPayments(15);
		if (payments.isEmpty()) {
			return "<b>💰 Recent sales</b>\n\nNo payments yet.";
		}

		var text = new StringBuilder("<b>💰 Recent sales</b>\n\n");
		for (var payment : payments) {
			text.append(DATE_TIME.format(payment.paidAt())).append(" · ")
					.append(payment.amount()).append(" ⭐ · ")
					.append(name(payment.userId(), payment.username()))
					.append(payment.refunded() ? " · <i>refunded</i>" : "")
					.append('\n');
		}
		return text.toString();
	}

	private String settings() {
		var config = monetization.config();
		return """
				<b>⚙️ Settings</b>

				Price: <b>%d Stars</b> for <b>%d days</b>
				Free limit: <b>%s</b>
				Ad: %s
				Support contact: %s

				Change with <code>/set price 150</code>, <code>/set days 30</code>, <code>/set limit 5</code>, <code>/set ad Your text</code>, <code>/set support @name</code>.
				Use <code>/set ad off</code> to remove the ad, or <code>/set NAME reset</code> to go back to the Render value.""".formatted(
				config.premiumPriceStars(), config.premiumDays(),
				config.freeDailyLimit() > 0 ? config.freeDailyLimit() + " stickers a day" : "unlimited",
				config.adText() == null ? "<i>none</i>" : escape(config.adText()),
				escape(config.supportContact()));
	}

	private static String commands() {
		return """
				<b>❓ Admin commands</b>

				<code>/admin</code> — open this dashboard
				<code>/user ID</code> — details of a user
				<code>/grant ID 30</code> — give 30 days of Premium
				<code>/grant ID lifetime</code> — give lifetime Premium
				<code>/revoke ID</code> — remove Premium
				<code>/set price|days|limit|ad|support VALUE</code> — change a setting
				<code>/broadcast TEXT</code> — message every user

				Users find their ID with /myid.""";
	}

	private void grant(long chatId, String[] arguments) {
		var userId = userId(arguments);
		if (userId == null || arguments.length < 3) {
			send(chatId, "Use <code>/grant ID 30</code> or <code>/grant ID lifetime</code>.", null);
			return;
		}

		var amount = arguments[2].strip().toLowerCase(Locale.ROOT);
		if (amount.equals("lifetime")) {
			monetization.grantLifetime(userId);
			send(chatId, "✅ " + describe(userId) + " now has <b>lifetime Premium</b>.", null);
			return;
		}

		int days;
		try {
			days = Integer.parseInt(amount);
		} catch (NumberFormatException _) {
			days = 0;
		}

		if (days < 1 || days > 3650) {
			send(chatId, "The number of days must be from 1 to 3650, or <code>lifetime</code>.", null);
			return;
		}

		var until = monetization.grantDays(userId, days);
		send(chatId, until == null
				? "ℹ️ " + describe(userId) + " already has lifetime Premium."
				: "✅ " + describe(userId) + " has Premium until <b>" + DATE.format(until) + "</b>.", null);
	}

	private void revoke(long chatId, String[] arguments) {
		var userId = userId(arguments);
		if (userId == null) {
			send(chatId, "Use <code>/revoke ID</code>.", null);
			return;
		}

		monetization.revoke(userId);
		var note = monetization.config().lifetimeUsers().contains(Long.toString(userId))
				? "\nThey are still listed in PREMIUM_USERS on Render, so they keep lifetime Premium until you remove them there."
				: "";
		send(chatId, "✅ Premium removed from " + describe(userId) + "." + note, null);
	}

	private void user(long chatId, String[] arguments) {
		var userId = userId(arguments);
		if (userId == null) {
			send(chatId, "Use <code>/user ID</code>.", null);
			return;
		}

		var user = monetization.store().user(userId);
		if (user.isEmpty()) {
			send(chatId, "No user with ID <code>" + userId + "</code> has used the bot yet.", null);
			return;
		}

		var info = user.get();
		var premium = monetization.hasLifetimePremium(userId) ? "lifetime"
				: monetization.premiumExpiration(userId) != null ? "until " + DATE.format(monetization.premiumExpiration(userId))
				: "no";
		send(chatId, """
				<b>%s</b>
				ID: <code>%d</code>
				First seen: %s
				Last seen: %s
				Stickers: %d total, %d today
				Premium: %s""".formatted(
				name(info.id(), info.username()) + (info.firstName() == null ? "" : " (" + escape(info.firstName()) + ")"),
				info.id(), DATE_TIME.format(info.firstSeen()), DATE_TIME.format(info.lastSeen()),
				info.stickers(), monetization.store().usage(userId, today()), premium), null);
	}

	private void set(long chatId, String[] arguments) {
		var setting = arguments.length > 1 ? Setting.of(arguments[1]) : null;
		if (setting == null || arguments.length < 3) {
			send(chatId, settings(), null);
			return;
		}

		var value = arguments[2].strip();
		var isReset = value.equalsIgnoreCase("reset") || (setting == Setting.AD && value.equalsIgnoreCase("off"));

		try {
			if (setting == Setting.AD && value.equalsIgnoreCase("off")) {
				// an empty ad is stored as "off" so it also overrides an AD_TEXT set on Render
				monetization.updateSetting(setting, "off");
			} else {
				monetization.updateSetting(setting, isReset ? null : value);
			}
		} catch (IllegalArgumentException e) {
			send(chatId, "⚠️ " + escape(String.valueOf(e.getMessage())), null);
			return;
		}

		send(chatId, "✅ Saved.\n\n" + settings(), null);
		if (setting == Setting.PRICE || setting == Setting.DAYS || setting == Setting.LIMIT) {
			bot.applyProfile();
		}
	}

	private void broadcast(long chatId, String text) {
		var parts = text.strip().split("\\s+", 2);
		if (parts.length < 2 || parts[1].isBlank()) {
			send(chatId, "Use <code>/broadcast Your message</code>. It is sent as plain text to every user.", null);
			return;
		}

		var announcement = parts[1].strip();
		var recipients = monetization.store().allUserIds();
		send(chatId, "📣 Sending to " + recipients.size() + " users…", null);

		Thread.ofVirtual().name("broadcast").start(() -> {
			int sent = 0, failed = 0;
			for (var recipient : recipients) {
				try {
					bot.execute(new SendMessage(recipient, announcement));
					sent++;
				} catch (TelegramApiException _) {
					failed++;
				}

				try {
					Thread.sleep(BROADCAST_PAUSE);
				} catch (InterruptedException _) {
					Thread.currentThread().interrupt();
					break;
				}
			}

			send(chatId, "📣 Broadcast finished: <b>" + sent + "</b> delivered, " + failed + " failed (usually people who blocked the bot).", null);
		});
	}

	private void send(long chatId, String html, @Nullable InlineKeyboardMarkup keyboard) {
		var message = new SendMessage(chatId, html)
				.parseMode(ParseMode.HTML)
				.linkPreviewOptions(new LinkPreviewOptions().isDisabled(true));
		if (keyboard != null) {
			message.replyMarkup(keyboard);
		}

		try {
			bot.execute(message);
		} catch (TelegramApiException e) {
			LOGGER.at(Level.WARN).setCause(e).log("Unable to send an admin message");
		}
	}

	private static InlineKeyboardMarkup keyboard() {
		return new InlineKeyboardMarkup(
				new InlineKeyboardButton[] {button("📊 Stats", "stats"), button("👥 Users", "users")},
				new InlineKeyboardButton[] {button("⭐ Premium", "premium"), button("💰 Sales", "sales")},
				new InlineKeyboardButton[] {button("⚙️ Settings", "settings"), button("❓ Commands", "help")});
	}

	private static InlineKeyboardButton button(String text, String section) {
		return new InlineKeyboardButton(text).callbackData(CALLBACK_PREFIX + section);
	}

	private String describe(long userId) {
		var username = monetization.store().user(userId).map(UserInfo::username).orElse(null);
		return name(userId, username);
	}

	private String userLine(UserInfo user) {
		var badge = monetization.isPremium(user.id()) ? " ⭐" : "";
		return name(user.id(), user.username()) + badge + " · " + user.stickers() + " stickers · " + DATE_TIME.format(user.lastSeen());
	}

	private static String premiumLine(PremiumInfo user) {
		var until = user.until() == null ? "lifetime" : "until " + DATE.format(user.until());
		return name(user.userId(), user.username()) + " · " + until + " · " + user.source();
	}

	private static String name(long userId, @Nullable String username) {
		return (username == null ? "" : "@" + escape(username) + " ") + "<code>" + userId + "</code>";
	}

	private static @Nullable Long userId(String[] arguments) {
		if (arguments.length < 2) {
			return null;
		}

		try {
			return Long.parseLong(arguments[1].strip());
		} catch (NumberFormatException _) {
			return null;
		}
	}

	private static String command(String text) {
		var first = text.strip().split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
		var at = first.indexOf('@');
		return at == -1 ? first : first.substring(0, at);
	}

	private LocalDate today() {
		return LocalDate.ofInstant(monetization.now(), ZoneOffset.UTC);
	}

	static String escape(String text) {
		return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}
}
