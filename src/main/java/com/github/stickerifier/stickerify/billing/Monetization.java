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
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Free usage limits, Premium users paying with Telegram Stars, and the settings the admin can change.
 * Everything is saved in a {@link Store}, so it survives restarts when the store is a database.
 */
public final class Monetization {

	public static final String PREMIUM_PAYLOAD = "premium";
	public static final String PREMIUM_YEAR_PAYLOAD = "premium_year";
	public static final int YEAR_DAYS = 365;
	public static final int MAX_CHANNELS = 5;
	public static final String STARS_CURRENCY = "XTR";
	public static final String DEFAULT_SUPPORT_CONTACT = "@Sahelyon";

	private final Config baseConfig;
	private final Store store;
	private final Clock clock;
	private volatile Config config;
	private volatile Instant loadedAt;

	/** How often settings are read again, so changes made directly in the database apply without a restart. */
	private static final Duration RELOAD_EVERY = Duration.ofSeconds(30);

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
		this.loadedAt = clock.instant();
	}

	public Config config() {
		var now = clock.instant();
		if (now.isAfter(loadedAt.plus(RELOAD_EVERY))) {
			loadedAt = now;
			try {
				config = Setting.apply(baseConfig, store.settings());
			} catch (RuntimeException _) {
				// keep the last settings if the database can't be reached or holds a bad value
			}
		}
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
		loadedAt = clock.instant();
		return config;
	}

	/**
	 * Records the user's visit, so they show up in the stats and can receive broadcasts.
	 */
	public void identify(long userId, @Nullable String username, @Nullable String firstName) {
		store.touchUser(userId, username, firstName, now());
	}

	public boolean hasLifetimePremium(long userId) {
		return config().lifetimeUsers().contains(Long.toString(userId))
				|| store.premium(userId).map(Grant::isLifetime).orElse(false);
	}

	public boolean isPremium(long userId) {
		return config().lifetimeUsers().contains(Long.toString(userId))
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
		return config().freeDailyLimit() > 0;
	}

	public boolean canConvert(long userId) {
		return !hasDailyLimit() || isPremium(userId) || store.usage(userId, today()) < config().freeDailyLimit();
	}

	public void recordConversion(long userId) {
		store.addUsage(userId, today());
	}

	public int remainingToday(long userId) {
		return Math.max(0, config().freeDailyLimit() - store.usage(userId, today()));
	}

	/**
	 * Extends the Premium period of the user after a payment, ignoring payments that were already processed.
	 *
	 * @param userId the user who paid
	 * @param plan the plan that was bought
	 * @param chargeId the Telegram payment charge identifier
	 * @param amount the Stars paid
	 * @param paidAt when the payment happened
	 * @return the new expiration of the Premium period, {@code null} if the user has lifetime Premium
	 */
	public @Nullable Instant grantPremium(long userId, Plan plan, String chargeId, int amount, Instant paidAt) {
		var days = plan.days(config);
		if (!store.savePayment(chargeId, userId, amount, days, paidAt)) {
			return premiumExpiration(userId);
		}

		return extend(userId, days, paidAt, Grant.PAYMENT);
	}

	/**
	 * @return the plans users can buy right now: the monthly one, plus the yearly one if it has a price
	 */
	public List<Plan> plans() {
		return config().yearlyPriceStars() > 0 ? List.of(Plan.MONTH, Plan.YEAR) : List.of(Plan.MONTH);
	}

	/**
	 * Whether free users must join the sponsor channels before converting a file.
	 */
	public boolean hasChannelGate() {
		return !config().channels().isEmpty();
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
		var days = store.refundPayment(chargeId);
		if (days == 0) {
			return;
		}

		var grant = store.premium(userId);
		var until = grant.map(Grant::until).orElse(null);
		if (grant.isPresent() && until != null) {
			store.savePremium(userId, until.minus(Duration.ofDays(days)), grant.get().source());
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
						&& Plan.ofPayload(user.invoicePayload()) != null)
				.sorted(Comparator.comparingInt(StarTransaction::date))
				.toList();

		for (var transaction : payments) {
			var source = (TransactionPartnerUser) Objects.requireNonNull(transaction.source());
			var userId = source.user().id();
			var days = Objects.requireNonNull(Plan.ofPayload(source.invoicePayload())).days(config);
			if (store.savePayment(transaction.id(), userId, transaction.amount(), days, Instant.ofEpochSecond(transaction.date()))) {
				added++;
				if (refunded.containsKey(transaction.id())) {
					store.refundPayment(transaction.id());
				} else {
					extend(userId, days, Instant.ofEpochSecond(transaction.date()), Grant.PAYMENT);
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
		YEARLY("yearly"),
		LIMIT("limit"),
		AD("ad"),
		AD_PHOTO("ad_photo"),
		AD_BUTTON("ad_button"),
		CHANNELS("channels"),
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
				case YEARLY -> requireNumber(trimmed, 0, 1_000_000);
				case LIMIT -> requireNumber(trimmed, 0, 10_000);
				case AD, AD_PHOTO, SUPPORT -> {
					if (trimmed.isEmpty() || trimmed.length() > 500) {
						throw new IllegalArgumentException("Use between 1 and 500 characters.");
					}
				}
				case AD_BUTTON -> {
					if (!isOff(trimmed)) {
						AdButton.parse(trimmed);
					}
				}
				case CHANNELS -> {
					if (!isOff(trimmed)) {
						return Channel.parseAll(trimmed).stream().map(Channel::toString).collect(Collectors.joining(", "));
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

		static boolean isOff(@Nullable String value) {
			return value != null && value.strip().equalsIgnoreCase("off");
		}

		static Config apply(Config base, Map<String, String> settings) {
			var price = settings.containsKey(PRICE.key) ? Integer.parseInt(settings.get(PRICE.key)) : base.premiumPriceStars();
			var days = settings.containsKey(DAYS.key) ? Integer.parseInt(settings.get(DAYS.key)) : base.premiumDays();
			var yearly = settings.containsKey(YEARLY.key) ? Integer.parseInt(settings.get(YEARLY.key)) : base.yearlyPriceStars();
			var limit = settings.containsKey(LIMIT.key) ? Integer.parseInt(settings.get(LIMIT.key)) : base.freeDailyLimit();
			var ad = text(settings, AD, base.adText());
			var adPhoto = text(settings, AD_PHOTO, base.adPhoto());
			var adButton = settings.containsKey(AD_BUTTON.key)
					? (isOff(settings.get(AD_BUTTON.key)) ? null : AdButton.parse(settings.get(AD_BUTTON.key)))
					: base.adButton();
			var channels = settings.containsKey(CHANNELS.key)
					? (isOff(settings.get(CHANNELS.key)) ? List.<Channel>of() : Channel.parseAll(settings.get(CHANNELS.key)))
					: base.channels();
			var support = settings.containsKey(SUPPORT.key) ? settings.get(SUPPORT.key) : base.supportContact();
			return new Config(limit, price, days, yearly, ad, adPhoto, adButton, Objects.requireNonNull(support), channels,
					base.lifetimeUsers(), base.adminIds());
		}

		private static @Nullable String text(Map<String, String> settings, Setting setting, @Nullable String fallback) {
			var value = settings.containsKey(setting.key) ? settings.get(setting.key) : fallback;
			return isOff(value) ? null : value;
		}
	}

	/**
	 * Settings of the paid plan and of the sponsored messages, read from the environment.
	 *
	 * @param freeDailyLimit stickers a free user can make each day, 0 or less to disable the limit
	 * @param premiumPriceStars price of Premium in Telegram Stars
	 * @param premiumDays how many days of Premium a payment buys
	 * @param adText sponsored message shown to free users, in Markdown, {@code null} to show none
	 * @param yearlyPriceStars price of a year of Premium in Telegram Stars, 0 to not offer it
	 * @param adPhoto picture shown with the sponsored message (a URL or a Telegram file id), {@code null} for none
	 * @param adButton link button under the sponsored message, {@code null} for none
	 * @param supportContact who users should contact for payment issues
	 * @param channels channels free users must join before converting a file, empty for none
	 * @param lifetimeUsers numeric identifiers of users with lifetime Premium
	 * @param adminIds numeric identifiers of the users who can use the admin panel
	 */
	public record Config(int freeDailyLimit, int premiumPriceStars, int premiumDays, int yearlyPriceStars,
						 @Nullable String adText, @Nullable String adPhoto, @Nullable AdButton adButton, String supportContact,
						 List<Channel> channels, Set<String> lifetimeUsers, Set<String> adminIds) {

		public Config(int freeDailyLimit, int premiumPriceStars, int premiumDays, @Nullable String adText, String supportContact) {
			this(freeDailyLimit, premiumPriceStars, premiumDays, adText, supportContact, Set.of(), Set.of());
		}

		public Config(int freeDailyLimit, int premiumPriceStars, int premiumDays, @Nullable String adText, String supportContact, Set<String> lifetimeUsers) {
			this(freeDailyLimit, premiumPriceStars, premiumDays, adText, supportContact, lifetimeUsers, Set.of());
		}

		public Config(int freeDailyLimit, int premiumPriceStars, int premiumDays, @Nullable String adText, String supportContact,
					  Set<String> lifetimeUsers, Set<String> adminIds) {
			this(freeDailyLimit, premiumPriceStars, premiumDays, 0, adText, null, null, supportContact, List.of(), lifetimeUsers, adminIds);
		}

		public static Config fromEnvironment() {
			var button = textEnv("AD_BUTTON");
			var channels = textEnv("SPONSOR_CHANNELS");
			return new Config(
					intEnv("FREE_DAILY_LIMIT", 5),
					intEnv("PREMIUM_PRICE_STARS", 100),
					intEnv("PREMIUM_DAYS", 30),
					intEnv("PREMIUM_YEAR_PRICE_STARS", 600),
					textEnv("AD_TEXT"),
					textEnv("AD_PHOTO"),
					button == null ? null : AdButton.tryParse(button),
					Objects.requireNonNullElse(textEnv("SUPPORT_CONTACT"), DEFAULT_SUPPORT_CONTACT),
					channels == null ? List.of() : Channel.tryParseAll(channels),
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

	/**
	 * A Premium plan users can buy with Stars.
	 */
	public enum Plan {
		MONTH(PREMIUM_PAYLOAD),
		YEAR(PREMIUM_YEAR_PAYLOAD);

		private final String payload;

		Plan(String payload) {
			this.payload = payload;
		}

		public String payload() {
			return payload;
		}

		public int days(Config config) {
			return this == YEAR ? YEAR_DAYS : config.premiumDays();
		}

		public int price(Config config) {
			return this == YEAR ? config.yearlyPriceStars() : config.premiumPriceStars();
		}

		public static @Nullable Plan ofPayload(@Nullable String payload) {
			return Arrays.stream(values()).filter(plan -> plan.payload.equals(payload)).findFirst().orElse(null);
		}
	}

	/**
	 * A channel users must join, written as {@code @username} for public channels,
	 * or {@code -100123456789 https://t.me/+invite} for private ones.
	 *
	 * @param chatId what the bot uses to check membership
	 * @param link where the Join button leads
	 */
	public record Channel(String chatId, String link) {

		private static final String PUBLIC = "@[A-Za-z][A-Za-z0-9_]{3,31}";
		private static final String PRIVATE = "-100\\d{5,20}";
		private static final String LINK = "https://t\\.me/\\S+";

		static List<Channel> parseAll(String value) {
			var entries = Arrays.stream(value.split("[,\\n]+")).map(String::strip).filter(entry -> !entry.isEmpty()).toList();
			if (entries.isEmpty() || entries.size() > MAX_CHANNELS) {
				throw new IllegalArgumentException("List from 1 to " + MAX_CHANNELS + " channels, separated by commas.");
			}
			return entries.stream().map(Channel::parse).toList();
		}

		static List<Channel> tryParseAll(String value) {
			try {
				return parseAll(value);
			} catch (IllegalArgumentException _) {
				return List.of();
			}
		}

		static Channel parse(String entry) {
			var parts = entry.strip().split("\\s+");
			if (parts.length == 1 && parts[0].matches(PUBLIC)) {
				return new Channel(parts[0], "https://t.me/" + parts[0].substring(1));
			}
			if (parts.length == 2 && parts[0].matches(PRIVATE) && parts[1].matches(LINK)) {
				return new Channel(parts[0], parts[1]);
			}
			throw new IllegalArgumentException("Write public channels as @name, and private ones as -100… followed by the invite link: " + entry);
		}

		@Override
		public String toString() {
			return chatId.startsWith("@") ? chatId : chatId + " " + link;
		}
	}

	/**
	 * The link button under the sponsored message, written as {@code Text | https://link}.
	 */
	public record AdButton(String text, String url) {

		static AdButton parse(String value) {
			var parts = value.split("\\|", 2);
			if (parts.length != 2 || parts[0].isBlank() || parts[0].strip().length() > 64
					|| !parts[1].strip().toLowerCase(Locale.ROOT).matches("(https?|tg)://\\S+")) {
				throw new IllegalArgumentException("Write the button as: Text | https://link");
			}
			return new AdButton(parts[0].strip(), parts[1].strip());
		}

		static @Nullable AdButton tryParse(String value) {
			try {
				return parse(value);
			} catch (IllegalArgumentException _) {
				return null;
			}
		}

		@Override
		public String toString() {
			return text + " | " + url;
		}
	}
}
