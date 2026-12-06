package com.github.stickerifier.stickerify.billing;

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
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Keeps track of free usage limits and Premium users paying with Telegram Stars.
 * <p>
 * Daily usage is kept in memory only, while Premium status can be rebuilt at any time
 * from the bot's Star transactions (see {@link #restore(Collection)}), so no database is needed.
 */
public final class Monetization {

	public static final String PREMIUM_PAYLOAD = "premium";
	public static final String STARS_CURRENCY = "XTR";
	public static final String DEFAULT_SUPPORT_CONTACT = "@Sahelyon";

	private final Config config;
	private final Clock clock;
	private final Map<Long, Instant> premiumUntil = new ConcurrentHashMap<>();
	private final Map<Long, DailyUsage> usage = new ConcurrentHashMap<>();
	private final Set<String> processedCharges = ConcurrentHashMap.newKeySet();
	private final Set<Long> lifetimeUsers = ConcurrentHashMap.newKeySet();

	public Monetization(Config config) {
		this(config, Clock.systemUTC());
	}

	public Monetization(Config config, Clock clock) {
		this.config = config;
		this.clock = clock;
	}

	public Config config() {
		return config;
	}

	/**
	 * Gives lifetime Premium to the user if their username or identifier is listed in {@link Config#lifetimeUsers()}.
	 *
	 * @param userId the identifier of the user
	 * @param username the username of the user, if any
	 * @return {@code true} if the user has lifetime Premium
	 */
	public boolean identify(long userId, @Nullable String username) {
		var listed = config.lifetimeUsers();
		if (listed.contains(Long.toString(userId))
				|| (username != null && listed.contains(username.toLowerCase(Locale.ROOT)))) {
			lifetimeUsers.add(userId);
		}

		return hasLifetimePremium(userId);
	}

	public boolean hasLifetimePremium(long userId) {
		return lifetimeUsers.contains(userId);
	}

	public boolean isPremium(long userId) {
		if (hasLifetimePremium(userId)) {
			return true;
		}

		var until = premiumUntil.get(userId);
		return until != null && until.isAfter(clock.instant());
	}

	public @Nullable Instant premiumExpiration(long userId) {
		var until = premiumUntil.get(userId);
		return until != null && until.isAfter(clock.instant()) ? until : null;
	}

	public boolean hasDailyLimit() {
		return config.freeDailyLimit() > 0;
	}

	public boolean canConvert(long userId) {
		return !hasDailyLimit() || isPremium(userId) || usedToday(userId) < config.freeDailyLimit();
	}

	public void recordConversion(long userId) {
		var today = today();
		usage.merge(userId, new DailyUsage(today, 1),
				(old, _) -> old.day().equals(today) ? new DailyUsage(today, old.count() + 1) : new DailyUsage(today, 1));
	}

	public int remainingToday(long userId) {
		return Math.max(0, config.freeDailyLimit() - usedToday(userId));
	}

	/**
	 * Extends the Premium period of the user, ignoring payments that were already processed.
	 *
	 * @param userId the user who paid
	 * @param chargeId the Telegram payment charge identifier
	 * @param paidAt when the payment happened
	 * @return the new expiration of the Premium period
	 */
	public Instant grantPremium(long userId, String chargeId, Instant paidAt) {
		if (!processedCharges.add(chargeId)) {
			return premiumUntil.getOrDefault(userId, paidAt);
		}

		var period = Duration.ofDays(config.premiumDays());
		var until = premiumUntil.merge(userId, paidAt.plus(period),
				(current, _) -> (current.isAfter(paidAt) ? current : paidAt).plus(period));
		return Objects.requireNonNull(until);
	}

	/**
	 * Removes the Premium period bought with a refunded payment.
	 *
	 * @param userId the user who got the refund
	 */
	public void revokePremium(long userId) {
		var period = Duration.ofDays(config.premiumDays());
		premiumUntil.computeIfPresent(userId, (_, until) -> until.minus(period));
	}

	/**
	 * Rebuilds the Premium status of all users from the Star transactions of the bot.
	 * Refunded payments are skipped, since a refund transaction has the same identifier as the original payment.
	 *
	 * @param transactions every Star transaction of the bot
	 * @return how many users currently have Premium
	 */
	public long restore(Collection<StarTransaction> transactions) {
		var refundedIds = transactions.stream()
				.filter(transaction -> transaction.receiver() != null)
				.map(StarTransaction::id)
				.collect(Collectors.toSet());

		transactions.stream()
				.filter(transaction -> !refundedIds.contains(transaction.id()))
				.filter(transaction -> transaction.source() instanceof TransactionPartnerUser user
						&& PREMIUM_PAYLOAD.equals(user.invoicePayload()))
				.sorted(Comparator.comparingInt(StarTransaction::date))
				.forEach(transaction -> {
					var user = (TransactionPartnerUser) transaction.source();
					grantPremium(user.user().id(), transaction.id(), Instant.ofEpochSecond(transaction.date()));
				});

		return premiumUntil.keySet().stream().filter(this::isPremium).count();
	}

	private int usedToday(long userId) {
		var current = usage.get(userId);
		return current != null && current.day().equals(today()) ? current.count() : 0;
	}

	private LocalDate today() {
		return LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
	}

	private record DailyUsage(LocalDate day, int count) {}

	/**
	 * Settings of the paid plan and of the sponsored messages.
	 *
	 * @param freeDailyLimit stickers a free user can make each day, 0 or less to disable the limit
	 * @param premiumPriceStars price of Premium in Telegram Stars
	 * @param premiumDays how many days of Premium a payment buys
	 * @param adText sponsored message shown to free users, in Markdown, {@code null} to show none
	 * @param supportContact who users should contact for payment issues
	 * @param lifetimeUsers lowercase usernames (without @) or numeric identifiers of users with lifetime Premium
	 */
	public record Config(int freeDailyLimit, int premiumPriceStars, int premiumDays, @Nullable String adText, String supportContact, Set<String> lifetimeUsers) {

		public Config(int freeDailyLimit, int premiumPriceStars, int premiumDays, @Nullable String adText, String supportContact) {
			this(freeDailyLimit, premiumPriceStars, premiumDays, adText, supportContact, Set.of());
		}

		public static Config fromEnvironment() {
			return new Config(
					intEnv("FREE_DAILY_LIMIT", 5),
					intEnv("PREMIUM_PRICE_STARS", 100),
					intEnv("PREMIUM_DAYS", 30),
					textEnv("AD_TEXT"),
					Objects.requireNonNullElse(textEnv("SUPPORT_CONTACT"), DEFAULT_SUPPORT_CONTACT),
					parseUsers(textEnv("PREMIUM_USERS")));
		}

		/**
		 * Parses a list like {@code "@alice, bob 123456"} into lowercase usernames and identifiers.
		 */
		public static Set<String> parseUsers(@Nullable String value) {
			if (value == null) {
				return Set.of();
			}

			return Arrays.stream(value.split("[,\\s]+"))
					.map(entry -> entry.strip().replaceFirst("^@", "").toLowerCase(Locale.ROOT))
					.filter(entry -> !entry.isEmpty())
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
