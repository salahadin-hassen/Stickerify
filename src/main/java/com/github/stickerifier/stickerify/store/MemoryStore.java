package com.github.stickerifier.stickerify.store;

import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A {@link Store} kept in memory, used when no database is configured. Everything is lost on restart.
 */
public final class MemoryStore implements Store {

	private final Map<Long, UserInfo> users = new ConcurrentHashMap<>();
	private final Map<Long, Map<LocalDate, Integer>> usage = new ConcurrentHashMap<>();
	private final Map<Long, Grant> premium = new ConcurrentHashMap<>();
	private final Map<String, PaymentInfo> payments = new ConcurrentHashMap<>();
	private final Map<String, String> settings = new ConcurrentHashMap<>();

	@Override
	public void touchUser(long userId, @Nullable String username, @Nullable String firstName, Instant now) {
		users.merge(userId, new UserInfo(userId, username, firstName, now, now, 0),
				(old, _) -> new UserInfo(userId, username, firstName, old.firstSeen(), now, old.stickers()));
	}

	@Override
	public int usage(long userId, LocalDate day) {
		return usage.getOrDefault(userId, Map.of()).getOrDefault(day, 0);
	}

	@Override
	public synchronized void addUsage(long userId, LocalDate day) {
		usage.computeIfAbsent(userId, _ -> new ConcurrentHashMap<>()).merge(day, 1, Integer::sum);
		users.computeIfPresent(userId, (_, user) -> new UserInfo(user.id(), user.username(), user.firstName(),
				user.firstSeen(), user.lastSeen(), user.stickers() + 1));
	}

	@Override
	public Optional<Grant> premium(long userId) {
		return Optional.ofNullable(premium.get(userId));
	}

	@Override
	public void savePremium(long userId, @Nullable Instant until, String source) {
		premium.put(userId, new Grant(until, source));
	}

	@Override
	public void deletePremium(long userId) {
		premium.remove(userId);
	}

	@Override
	public boolean savePayment(String chargeId, long userId, int amount, int days, Instant paidAt) {
		return payments.putIfAbsent(chargeId, new PaymentInfo(chargeId, userId, username(userId), amount, days, paidAt, false)) == null;
	}

	@Override
	public synchronized int refundPayment(String chargeId) {
		var payment = payments.get(chargeId);
		if (payment == null || payment.refunded()) {
			return 0;
		}

		payments.put(chargeId, new PaymentInfo(chargeId, payment.userId(), payment.username(), payment.amount(), payment.days(), payment.paidAt(), true));
		return payment.days();
	}

	@Override
	public Map<String, String> settings() {
		return Map.copyOf(settings);
	}

	@Override
	public void saveSetting(String key, @Nullable String value) {
		if (value == null) {
			settings.remove(key);
		} else {
			settings.put(key, value);
		}
	}

	@Override
	public Stats stats(LocalDate today, Instant now) {
		var weekAgo = now.minus(Duration.ofDays(7));
		var dayStart = today.atStartOfDay(java.time.ZoneOffset.UTC).toInstant();
		var weekStart = today.minusDays(6);
		var monthAgo = now.minus(Duration.ofDays(30));

		int stickersToday = 0, stickersWeek = 0, activeToday = 0, activeWeek = 0;
		for (var days : usage.values()) {
			int week = 0;
			for (var entry : days.entrySet()) {
				if (!entry.getKey().isBefore(weekStart)) {
					week += entry.getValue();
				}
			}

			int day = days.getOrDefault(today, 0);
			stickersToday += day;
			stickersWeek += week;
			activeToday += day > 0 ? 1 : 0;
			activeWeek += week > 0 ? 1 : 0;
		}

		var paid = payments.values().stream().filter(payment -> !payment.refunded()).toList();
		return new Stats(
				users.size(),
				(int) users.values().stream().filter(user -> !user.firstSeen().isBefore(dayStart)).count(),
				(int) users.values().stream().filter(user -> user.firstSeen().isAfter(weekAgo)).count(),
				activeToday, activeWeek,
				stickersToday, stickersWeek, users.values().stream().mapToInt(UserInfo::stickers).sum(),
				(int) premium.values().stream().filter(grant -> grant.isActive(now) && !grant.isLifetime()).count(),
				(int) premium.values().stream().filter(Grant::isLifetime).count(),
				paid.size(),
				payments.size() - paid.size(),
				paid.stream().mapToInt(PaymentInfo::amount).sum(),
				paid.stream().filter(payment -> payment.paidAt().isAfter(monthAgo)).mapToInt(PaymentInfo::amount).sum());
	}

	@Override
	public Optional<UserInfo> user(long userId) {
		return Optional.ofNullable(users.get(userId));
	}

	@Override
	public List<UserInfo> recentUsers(int limit) {
		return users.values().stream().sorted(Comparator.comparing(UserInfo::lastSeen).reversed()).limit(limit).toList();
	}

	@Override
	public List<PremiumInfo> premiumUsers(Instant now) {
		var result = new HashMap<Long, PremiumInfo>();
		premium.forEach((id, grant) -> {
			if (grant.isActive(now)) {
				result.put(id, new PremiumInfo(id, username(id), grant.until(), grant.source()));
			}
		});
		return result.values().stream().sorted(Comparator.comparingLong(PremiumInfo::userId)).toList();
	}

	@Override
	public List<PaymentInfo> recentPayments(int limit) {
		return payments.values().stream().sorted(Comparator.comparing(PaymentInfo::paidAt).reversed()).limit(limit).toList();
	}

	@Override
	public List<Long> allUserIds() {
		return List.copyOf(users.keySet());
	}

	private @Nullable String username(long userId) {
		var user = users.get(userId);
		return user == null ? null : user.username();
	}
}
