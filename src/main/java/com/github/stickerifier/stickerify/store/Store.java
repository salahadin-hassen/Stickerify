package com.github.stickerifier.stickerify.store;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Persistent data of the bot: users, daily usage, Premium grants, payments and admin settings.
 */
public interface Store {

	/**
	 * Records that the user sent a message, creating them on their first visit.
	 */
	void touchUser(long userId, @Nullable String username, @Nullable String firstName, Instant now);

	int usage(long userId, LocalDate day);

	/**
	 * Counts one more sticker for the user on that day.
	 */
	void addUsage(long userId, LocalDate day);

	Optional<Grant> premium(long userId);

	/**
	 * Saves the Premium grant of the user.
	 *
	 * @param until when Premium ends, {@code null} for lifetime Premium
	 * @param source who granted it: {@link Grant#PAYMENT} or {@link Grant#ADMIN}
	 */
	void savePremium(long userId, @Nullable Instant until, String source);

	void deletePremium(long userId);

	/**
	 * Saves a payment, unless one with the same charge identifier exists.
	 *
	 * @param days how many days of Premium the payment bought
	 * @return {@code true} if the payment is new
	 */
	boolean savePayment(String chargeId, long userId, int amount, int days, Instant paidAt);

	/**
	 * Marks a payment as refunded.
	 *
	 * @return the days of Premium the payment bought, or 0 if it doesn't exist or was refunded already
	 */
	int refundPayment(String chargeId);

	Map<String, String> settings();

	/**
	 * Saves an admin setting, or removes it when the value is {@code null}.
	 */
	void saveSetting(String key, @Nullable String value);

	Stats stats(LocalDate today, Instant now);

	Optional<UserInfo> user(long userId);

	List<UserInfo> recentUsers(int limit);

	List<PremiumInfo> premiumUsers(Instant now);

	List<PaymentInfo> recentPayments(int limit);

	List<Long> allUserIds();

	/**
	 * A Premium grant.
	 *
	 * @param until when it ends, {@code null} for lifetime
	 * @param source who granted it
	 */
	record Grant(@Nullable Instant until, String source) {
		public static final String PAYMENT = "payment";
		public static final String ADMIN = "admin";

		public boolean isLifetime() {
			return until == null;
		}

		public boolean isActive(Instant now) {
			return until == null || until.isAfter(now);
		}
	}

	record UserInfo(long id, @Nullable String username, @Nullable String firstName, Instant firstSeen, Instant lastSeen, int stickers) {}

	record PremiumInfo(long userId, @Nullable String username, @Nullable Instant until, String source) {}

	record PaymentInfo(String chargeId, long userId, @Nullable String username, int amount, int days, Instant paidAt, boolean refunded) {}

	record Stats(
			int users, int newToday, int newWeek, int activeToday, int activeWeek,
			int stickersToday, int stickersWeek, int stickersTotal,
			int premiumActive, int premiumLifetime,
			int payments, int refunds, int starsTotal, int starsMonth) {}
}
