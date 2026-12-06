package com.github.stickerifier.stickerify.billing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.stickerifier.stickerify.billing.Monetization.Setting;
import com.github.stickerifier.stickerify.store.MemoryStore;
import com.pengrad.telegrambot.model.User;
import com.pengrad.telegrambot.model.stars.StarTransaction;
import com.pengrad.telegrambot.model.stars.partner.TransactionPartnerUser;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

class MonetizationTest {

	private static final Instant NOW = Instant.parse("2026-12-06T10:00:00Z");
	private static final Monetization.Config CONFIG = new Monetization.Config(2, 100, 30, null, "@support");

	private final MemoryStore store = new MemoryStore();
	private final Monetization monetization = new Monetization(CONFIG, store, Clock.fixed(NOW, ZoneOffset.UTC));

	@Test
	void freeUserIsLimitedPerDay() {
		assertTrue(monetization.canConvert(1));
		monetization.recordConversion(1);
		assertEquals(1, monetization.remainingToday(1));
		monetization.recordConversion(1);

		assertFalse(monetization.canConvert(1));
		assertEquals(0, monetization.remainingToday(1));
		assertTrue(monetization.canConvert(2));
	}

	@Test
	void limitResetsTheNextDay() {
		monetization.recordConversion(1);
		monetization.recordConversion(1);

		var tomorrow = new Monetization(CONFIG, store, Clock.fixed(NOW.plus(Duration.ofDays(1)), ZoneOffset.UTC));
		assertTrue(tomorrow.canConvert(1));
	}

	@Test
	void disabledLimitAllowsEverything() {
		var unlimited = new Monetization(new Monetization.Config(0, 100, 30, null, "@support"), store, Clock.fixed(NOW, ZoneOffset.UTC));
		for (int i = 0; i < 50; i++) {
			unlimited.recordConversion(1);
		}

		assertTrue(unlimited.canConvert(1));
	}

	@Test
	void paymentGivesPremium() {
		monetization.recordConversion(1);
		monetization.recordConversion(1);
		var until = monetization.grantPremium(1, Monetization.Plan.MONTH, "charge", 100, NOW);

		assertEquals(NOW.plus(Duration.ofDays(30)), until);
		assertTrue(monetization.isPremium(1));
		assertTrue(monetization.canConvert(1));
	}

	@Test
	void paymentsStackAndAreCountedOnce() {
		monetization.grantPremium(1, Monetization.Plan.MONTH, "first", 100, NOW);
		var until = monetization.grantPremium(1, Monetization.Plan.MONTH, "second", 100, NOW);
		assertEquals(NOW.plus(Duration.ofDays(60)), until);

		var repeated = monetization.grantPremium(1, Monetization.Plan.MONTH, "second", 100, NOW);
		assertEquals(until, repeated);
		assertEquals(2, store.stats(NOW.atZone(ZoneOffset.UTC).toLocalDate(), NOW).payments());
	}

	@Test
	void expiredPremiumIsNotActive() {
		monetization.grantPremium(1, Monetization.Plan.MONTH, "old", 100, NOW.minus(Duration.ofDays(31)));

		assertFalse(monetization.isPremium(1));
		assertNull(monetization.premiumExpiration(1));
	}

	@Test
	void refundRemovesThePaidDays() {
		monetization.grantPremium(1, Monetization.Plan.MONTH, "charge", 100, NOW);
		monetization.refund(1, "charge");

		assertFalse(monetization.isPremium(1));
		monetization.refund(1, "charge");
		assertEquals(1, store.stats(NOW.atZone(ZoneOffset.UTC).toLocalDate(), NOW).refunds());
	}

	@Test
	void adminGrantsDaysAndLifetime() {
		assertEquals(NOW.plus(Duration.ofDays(7)), monetization.grantDays(1, 7));
		assertEquals(NOW.plus(Duration.ofDays(14)), monetization.grantDays(1, 7));

		monetization.grantLifetime(2);
		assertTrue(monetization.hasLifetimePremium(2));
		assertNull(monetization.grantDays(2, 7));
		assertNull(monetization.grantPremium(2, Monetization.Plan.MONTH, "charge", 100, NOW));

		monetization.revoke(1);
		monetization.revoke(2);
		assertFalse(monetization.isPremium(1));
		assertFalse(monetization.isPremium(2));
	}

	@Test
	void lifetimeIdsAreParsed() {
		assertEquals(Set.of("123", "456"), Monetization.Config.parseIds(" 123, @Sahelyon 456,,abc"));
		assertTrue(Monetization.Config.parseIds(null).isEmpty());
	}

	@Test
	void lifetimeUserFromEnvironment() {
		var config = new Monetization.Config(1, 100, 30, null, "@support", Set.of("42"));
		var lifetime = new Monetization(config, store, Clock.fixed(NOW, ZoneOffset.UTC));

		lifetime.recordConversion(42);
		lifetime.recordConversion(42);
		assertTrue(lifetime.isPremium(42));
		assertTrue(lifetime.hasLifetimePremium(42));
		assertTrue(lifetime.canConvert(42));
		assertNull(lifetime.premiumExpiration(42));
		assertFalse(lifetime.isPremium(8));
	}

	@Test
	void settingsOverrideTheEnvironmentAndSurviveRestarts() {
		monetization.updateSetting(Setting.PRICE, "150");
		monetization.updateSetting(Setting.LIMIT, "0");
		monetization.updateSetting(Setting.AD, "Visit @shop");
		assertEquals(150, monetization.config().premiumPriceStars());
		assertFalse(monetization.hasDailyLimit());
		assertEquals("Visit @shop", monetization.config().adText());

		var restarted = new Monetization(CONFIG, store, Clock.fixed(NOW, ZoneOffset.UTC));
		assertEquals(150, restarted.config().premiumPriceStars());

		restarted.updateSetting(Setting.AD, "off");
		assertNull(restarted.config().adText());
		restarted.updateSetting(Setting.PRICE, null);
		assertEquals(100, restarted.config().premiumPriceStars());

		assertThrows(IllegalArgumentException.class, () -> restarted.updateSetting(Setting.PRICE, "free"));
		assertThrows(IllegalArgumentException.class, () -> restarted.updateSetting(Setting.DAYS, "0"));
	}

	@Test
	void restoreAddsMissingPaymentsAndRefunds() {
		var date = (int) NOW.minus(Duration.ofDays(1)).getEpochSecond();
		var transactions = List.of(
				payment("paid", 1, "premium", date),
				payment("refunded", 2, "premium", date),
				refund("refunded", 2, date),
				payment("other", 3, "something-else", date));

		assertEquals(2, monetization.restore(transactions));
		assertTrue(monetization.isPremium(1));
		assertFalse(monetization.isPremium(2));
		assertFalse(monetization.isPremium(3));

		assertEquals(0, monetization.restore(transactions));
		assertTrue(monetization.isPremium(1));
	}

	@Test
	void yearlyPlanGivesAYearAndItsRefundRemovesIt() {
		var until = monetization.grantPremium(1, Monetization.Plan.YEAR, "year", 600, NOW);
		assertEquals(NOW.plus(Duration.ofDays(365)), until);

		monetization.grantPremium(1, Monetization.Plan.MONTH, "month", 100, NOW);
		monetization.refund(1, "year");
		assertEquals(NOW.plus(Duration.ofDays(30)), monetization.premiumExpiration(1));
	}

	@Test
	void yearlyPlanIsOfferedOnlyWithAPrice() {
		assertEquals(List.of(Monetization.Plan.MONTH), monetization.plans());
		monetization.updateSetting(Setting.YEARLY, "600");
		assertEquals(List.of(Monetization.Plan.MONTH, Monetization.Plan.YEAR), monetization.plans());
		assertEquals(600, Monetization.Plan.YEAR.price(monetization.config()));
	}

	@Test
	void channelsAreValidatedAndCanBeTurnedOff() {
		assertFalse(monetization.hasChannelGate());
		monetization.updateSetting(Setting.CHANNELS, " @first_channel, -1001234567890 https://t.me/+abcDEF ");

		var channels = monetization.config().channels();
		assertEquals(2, channels.size());
		assertEquals("https://t.me/first_channel", channels.get(0).link());
		assertEquals("-1001234567890", channels.get(1).chatId());
		assertEquals("https://t.me/+abcDEF", channels.get(1).link());
		assertTrue(monetization.hasChannelGate());

		assertThrows(IllegalArgumentException.class, () -> monetization.updateSetting(Setting.CHANNELS, "t.me/nope"));
		assertThrows(IllegalArgumentException.class, () -> monetization.updateSetting(Setting.CHANNELS, "-1001234567890"));
		assertEquals(2, monetization.config().channels().size());

		monetization.updateSetting(Setting.CHANNELS, "off");
		assertFalse(monetization.hasChannelGate());
	}

	@Test
	void adButtonIsValidated() {
		monetization.updateSetting(Setting.AD_BUTTON, "Open shop | https://t.me/shop");
		var button = java.util.Objects.requireNonNull(monetization.config().adButton());
		assertEquals("Open shop", button.text());
		assertEquals("https://t.me/shop", button.url());

		assertThrows(IllegalArgumentException.class, () -> monetization.updateSetting(Setting.AD_BUTTON, "no link"));
		monetization.updateSetting(Setting.AD_BUTTON, "off");
		assertNull(monetization.config().adButton());
	}

	@Test
	void restoreUsesThePlanOfEachPayment() {
		var date = (int) NOW.minus(Duration.ofDays(1)).getEpochSecond();
		assertEquals(1, monetization.restore(List.of(payment("y", 1, "premium_year", date))));
		assertEquals(NOW.minus(Duration.ofDays(1)).plus(Duration.ofDays(365)), monetization.premiumExpiration(1));
	}

	private static StarTransaction payment(String id, long userId, String payload, int date) {
		var partner = new TransactionPartnerUser("invoice_payment", new User(userId), null, payload, null, null, null, null, null);
		return new StarTransaction(id, 100, null, date, partner, null);
	}

	private static StarTransaction refund(String id, long userId, int date) {
		var partner = new TransactionPartnerUser("invoice_payment", new User(userId), null, "premium", null, null, null, null, null);
		return new StarTransaction(id, 100, null, date, null, partner);
	}
}
