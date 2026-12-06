package com.github.stickerifier.stickerify.billing;

import com.github.stickerifier.stickerify.store.MemoryStore;
import com.github.stickerifier.stickerify.store.Store;
import com.github.stickerifier.stickerify.store.Store.Grant;
import com.pengrad.telegrambot.model.stars.StarTransaction;
import com.pengrad.telegrambot.model.stars.partner.TransactionPartnerUser;
import org.jspecify.annotations.Nullable;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Free usage limits, Premium users paying with Telegram Stars, and the settings the admin can change.
 * Everything is saved in a {@link Store}, so it survives restarts when the store is a database.
 */
public final class Monetization {

	public static final String PREMIUM_PAYLOAD = "premium";
	public static final String STARS_CURRENCY = "XTR";
	public static final String DEFAULT_SUPPORT_CONTACT = "@Sahelyon";

	private final Config baseConfig;
	private final Store store;
	private final Clock clock;
	private volatile Config config;

	public Monetization(Config config) {
		this(config, new MemoryStore(), Clock.systemUTC());
	}

	public Monetization(Config config, Clock clock) {
		this(config, new MemoryStore(), clock);
	}

	public Monetization(Config config, Store store, Clock clock) {
		this.baseConfig = config;
		this.store = store;
		this.clock = clock;
		this.config = Setting.apply(config, store.settings());
	}

	public Config config() {
		return config;
	}

	public Store store() {
		return store;
	}

	public Instant now() {
		return clock.instant();
	}

	/**
	 * Changes a setting from the admin panel. It overrides the value from the environment until it is reset.
	 *
	 * @param setting the setting to change
	 * @param value the new value, or {@code null} to go back to the environment's value
	 * @return the updated settings
	 * @throws IllegalArgumentException if the value is not valid for the setting
	 */
	public Config updateSetting(Setting setting, @Nullable String value) {
		var normalized = value == null ? null : setting.validate(value);
		store.saveSetting(setting.key(), normalized);
		config = Setting.apply(baseConfig, store.settings());
		return config;
	}

	/**
	 * Records the user's visit, so they show up in the stats and can receive broadcasts.
	 */
	public void identify(long userId, @Nullable String username, @Nullable String firstName) {
		store.touchUser(userId, username, firstName, now());
	}

	public boolean hasLifetimePremium(long userId) {
		return config.lifetimeUsers().contains(Long.toString(userId))
				|| store.premium(userId).map(Grant::isLifetime).orElse(false);
	}

	public boolean isPremium(long userId) {
		return config.lifetimeUsers().contains(Long.toString(userId))
				|| store.premium(userId).map(grant -> grant.isActive(now())).orElse(false);
	}

	/**
	 * @return when the user's time-limited Premium ends, or {@code null} if they don't have it (or have lifetime Premium)
	 */
	public @Nullable Instant premiumExpiration(long userId) {
		return store.premium(userId)
				.filter(grant -> !grant.isLifetime() && grant.isActive(now()))
				.map(Grant::until)
				.orElse(null);
	}

	public boolean hasDailyLimit() {
		return config.freeDailyLimit() > 0;
	}

	public boolean canConvert(long userId) {
		return !hasDailyLimit() || isPremium(userId) || store.usage(userId, today()) < config.freeDailyLimit();
	}

	public void recordConversion(long userId) {
		store.addUsage(userId, today());
	}

	public int remainingToday(long userId) {
		return Math.max(0, config.freeDailyLimit() - store.usage(userId, today()));
	}

	/**
	 * Extends the Premium period of the user after a payment, ignoring payments that were already processed.
	 *
	 * @param userId the user who paid
	 * @param chargeId the Telegram payment charge identifier
	 * @param amount the Stars paid
	 * @param paidAt when the payment happened
	 * @return the new expiration of the Premium period, {@code null} if the user has lifetime Premium
	 */
	public @Nullable Instant grantPremium(long userId, String chargeId, int amount, Instant paidAt) {
		if (!store.savePayment(chargeId, userId, amount, paidAt)) {
			return premiumExpiration(userId);
		}

		return extend(userId, config.premiumDays(), paidAt, Grant.PAYMENT);
	}

	/**
	 * Gives Premium days to a user from the admin panel, on top of any time they have left.
	 *
	 * @return the new expiration, {@code null} if the user has lifetime Premium
	 */
	public @Nullable Instant grantDays(long userId, int days) {
		return extend(userId, days, now(), Grant.ADMIN);
	}

	public void grantLifetime(long userId) {
		store.savePremium(userId, null, Grant.ADMIN);
	}

	/**
	 * Removes any Premium granted to the user. Users listed in {@code PREMIUM_USERS} keep it.
	 */
	public void revoke(long userId) {
		store.deletePremium(userId);
	}

	/**
	 * Removes the Premium days bought with a refunded payment.
	 */
	public void refund(long userId, String chargeId) {
		if (!store.refundPayment(chargeId)) {
			return;
		}

		var grant = store.premium(userId);
		var until = grant.map(Grant::until).orElse(null);
		if (grant.isPresent() && until != null) {
			store.savePremium(userId, until.minus(Duration.ofDays(config.premiumDays())), grant.get().source());
		}
	}

	/**
	 * Brings the database in line with the bot's Star transactions, in case payments or refunds happened
	 * while it was offline, or the database was reset.
	 *
	 * @param transactions every Star transaction of the bot
	 * @return how many payments were added
	 */
	public int restore(Collection<StarTransaction> transactions) {
		int added = 0;
		var refunded = transactions.stream()
				.filter(transaction -> transaction.receiver() instanceof TransactionPartnerUser)
				.collect(Collectors.toMap(StarTransaction::id, transaction -> ((TransactionPartnerUser) Objects.requireNonNull(transaction.receiver())).user().id(), (a, _) -> a));

		var payments = transactions.stream()
				.filter(transaction -> transaction.source() instanceof TransactionPartnerUser user
						&& PREMIUM_PAYLOAD.equals(user.invoicePayload()))
				.sorted(Comparator.comparingInt(StarTransaction::date))
				.toList();

		for (var transaction : payments) {
			var userId = ((TransactionPartnerUser) Objects.requireNonNull(transaction.source())).user().id();
			if (store.savePayment(transaction.id(), userId, transaction.amount(), Instant.ofEpochSecond(transaction.date()))) {
				added++;
				if (refunded.containsKey(transaction.id())) {
					store.refundPayment(transaction.id());
				} else {
					extend(userId, config.premiumDays(), Instant.ofEpochSecond(transaction.date()), Grant.PAYMENT);
				}
			}
		}

		refunded.forEach((chargeId, userId) -> refund(userId, chargeId));
		return added;
	}

	private @Nullable Instant extend(long userId, int days, Instant from, String source) {
		var current = store.premium(userId);
		if (current.isPresent() && current.get().isLifetime()) {
			return null;
		}

		var currentUntil = current.map(Grant::until).orElse(null);
		var start = currentUntil != null && currentUntil.isAfter(from) ? currentUntil : from;
		var until = start.plus(Duration.ofDays(days));
		store.savePremium(userId, until, source);
		return until;
	}

	private LocalDate today() {
		return LocalDate.ofInstant(now(), ZoneOffset.UTC);
	}

	/**
	 * The settings the admin can change from Telegram with {@code /set <name> <value>}.
	 */
	public enum Setting {
		PRICE("price"),
		DAYS("days"),
		LIMIT("limit"),
		AD("ad"),
		SUPPORT("support");

		private final String key;

		Setting(String key) {
			this.key = key;
		}

		public String key() {
			return key;
		}

		public static @Nullable Setting of(String key) {
			return Arrays.stream(values()).filter(setting -> setting.key.equalsIgnoreCase(key)).findFirst().orElse(null);
		}

		String validate(String value) {
			var trimmed = value.strip();
			switch (this) {
				case PRICE -> requireNumber(trimmed, 1, 100_000);
				case DAYS -> requireNumber(trimmed, 1, 3650);
				case LIMIT -> requireNumber(trimmed, 0, 10_000);
				case AD, SUPPORT -> {
					if (trimmed.isEmpty() || trimmed.length() > 500) {
						throw new IllegalArgumentException("Use between 1 and 500 characters.");
					}
				}
			}
			return trimmed;
		}

		private static void requireNumber(String value, int min, int max) {
			try {
				var number = Integer.parseInt(value);
				if (number < min || number > max) {
					throw new IllegalArgumentException("Use a number from " + min + " to " + max + ".");
				}
			} catch (NumberFormatException _) {
				throw new IllegalArgumentException("Use a whole number.");
			}
		}

		static Config apply(Config base, Map<String, String> settings) {
			var price = settings.containsKey(PRICE.key) ? Integer.parseInt(settings.get(PRICE.key)) : base.premiumPriceStars();
			var days = settings.containsKey(DAYS.key) ? Integer.parseInt(settings.get(DAYS.key)) : base.premiumDays();
			var limit = settings.containsKey(LIMIT.key) ? Integer.parseInt(settings.get(LIMIT.key)) : base.freeDailyLimit();
			var ad = settings.containsKey(AD.key) ? settings.get(AD.key) : base.adText();
			if ("off".equalsIgnoreCase(ad)) {
				ad = null;
			}
			var support = settings.containsKey(SUPPORT.key) ? settings.get(SUPPORT.key) : base.supportContact();
			return new Config(limit, price, days, ad, Objects.requireNonNull(support), base.lifetimeUsers(), base.adminIds());
		}
	}

	/**
	 * Settings of the paid plan and of the sponsored messages, read from the environment.
	 *
	 * @param freeDailyLimit stickers a free user can make each day, 0 or less to disable the limit
	 * @param premiumPriceStars price of Premium in Telegram Stars
	 * @param premiumDays how many days of Premium a payment buys
	 * @param adText sponsored message shown to free users, in Markdown, {@code null} to show none
	 * @param supportContact who users should contact for payment issues
	 * @param lifetimeUsers numeric identifiers of users with lifetime Premium
	 * @param adminIds numeric identifiers of the users who can use the admin panel
	 */
	public record Config(int freeDailyLimit, int premiumPriceStars, int premiumDays, @Nullable String adText, String supportContact,
						 Set<String> lifetimeUsers, Set<String> adminIds) {

		public Config(int freeDailyLimit, int premiumPriceStars, int premiumDays, @Nullable String adText, String supportContact) {
			this(freeDailyLimit, premiumPriceStars, premiumDays, adText, supportContact, Set.of(), Set.of());
		}

		public Config(int freeDailyLimit, int premiumPriceStars, int premiumDays, @Nullable String adText, String supportContact, Set<String> lifetimeUsers) {
			this(freeDailyLimit, premiumPriceStars, premiumDays, adText, supportContact, lifetimeUsers, Set.of());
		}

		public static Config fromEnvironment() {
			return new Config(
					intEnv("FREE_DAILY_LIMIT", 5),
					intEnv("PREMIUM_PRICE_STARS", 100),
					intEnv("PREMIUM_DAYS", 30),
					textEnv("AD_TEXT"),
					Objects.requireNonNullElse(textEnv("SUPPORT_CONTACT"), DEFAULT_SUPPORT_CONTACT),
					parseIds(textEnv("PREMIUM_USERS")),
					parseIds(textEnv("ADMIN_IDS")));
		}

		/**
		 * Parses a list of numeric Telegram user identifiers like {@code "123, 456 789"}. Anything else is ignored.
		 */
		public static Set<String> parseIds(@Nullable String value) {
			if (value == null) {
				return Set.of();
			}

			return Arrays.stream(value.split("[,\\s]+"))
					.map(String::strip)
					.filter(entry -> entry.matches("\\d{1,20}"))
					.collect(Collectors.toUnmodifiableSet());
		}

		private static int intEnv(String name, int defaultValue) {
			var value = textEnv(name);
			if (value == null) {
				return defaultValue;
			}

			try {
				return Integer.parseInt(value);
			} catch (NumberFormatException _) {
				return defaultValue;
			}
		}

		private static @Nullable String textEnv(String name) {
			var value = System.getenv(name);
			return value == null || value.isBlank() ? null : value.strip();
		}
	}
}
