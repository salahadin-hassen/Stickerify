package com.github.stickerifier.stickerify.billing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pengrad.telegrambot.model.User;
import com.pengrad.telegrambot.model.stars.StarTransaction;
import com.pengrad.telegrambot.model.stars.partner.TransactionPartnerUser;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

class MonetizationTest {

	private static final Instant NOW = Instant.parse("2026-12-06T10:00:00Z");
	private static final Monetization.Config CONFIG = new Monetization.Config(2, 100, 30, null, "@support");

	private final Monetization monetization = new Monetization(CONFIG, Clock.fixed(NOW, ZoneOffset.UTC));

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

		var tomorrow = new Monetization(CONFIG, Clock.fixed(NOW.plus(Duration.ofDays(1)), ZoneOffset.UTC));
		tomorrow.recordConversion(1);
		assertTrue(tomorrow.canConvert(1));
	}

	@Test
	void disabledLimitAllowsEverything() {
		var unlimited = new Monetization(new Monetization.Config(0, 100, 30, null, "@support"), Clock.fixed(NOW, ZoneOffset.UTC));
		for (int i = 0; i < 50; i++) {
			unlimited.recordConversion(1);
		}

		assertTrue(unlimited.canConvert(1));
	}

	@Test
	void premiumUserIsUnlimited() {
		monetization.recordConversion(1);
		monetization.recordConversion(1);
		var until = monetization.grantPremium(1, "charge", NOW);

		assertEquals(NOW.plus(Duration.ofDays(30)), until);
		assertTrue(monetization.isPremium(1));
		assertTrue(monetization.canConvert(1));
	}

	@Test
	void paymentsStackAndAreCountedOnce() {
		monetization.grantPremium(1, "first", NOW);
		var until = monetization.grantPremium(1, "second", NOW);
		assertEquals(NOW.plus(Duration.ofDays(60)), until);

		var repeated = monetization.grantPremium(1, "second", NOW);
		assertEquals(until, repeated);
	}

	@Test
	void expiredPremiumIsNotActive() {
		monetization.grantPremium(1, "old", NOW.minus(Duration.ofDays(31)));

		assertFalse(monetization.isPremium(1));
		assertNull(monetization.premiumExpiration(1));
	}

	@Test
	void refundRemovesPremium() {
		monetization.grantPremium(1, "charge", NOW);
		monetization.revokePremium(1);

		assertFalse(monetization.isPremium(1));
	}

	@Test
	void restoreSkipsRefundsAndOtherPayloads() {
		var date = (int) NOW.minus(Duration.ofDays(1)).getEpochSecond();
		var transactions = List.of(
				payment("paid", 1, "premium", date),
				payment("refunded", 2, "premium", date),
				refund("refunded", 2, date),
				payment("other", 3, "something-else", date));

		var premiumUsers = monetization.restore(transactions);

		assertEquals(1, premiumUsers);
		assertTrue(monetization.isPremium(1));
		assertFalse(monetization.isPremium(2));
		assertFalse(monetization.isPremium(3));
	}

	@Test
	void lifetimeUsersAreParsed() {
		assertEquals(java.util.Set.of("sahelyon", "123", "bob"), Monetization.Config.parseUsers(" @Sahelyon, 123  bob,,"));
		assertTrue(Monetization.Config.parseUsers(null).isEmpty());
	}

	@Test
	void lifetimeUserMatchedByUsernameOrId() {
		var config = new Monetization.Config(1, 100, 30, null, "@support", Monetization.Config.parseUsers("@Sahelyon, 42"));
		var lifetime = new Monetization(config, Clock.fixed(NOW, ZoneOffset.UTC));

		assertTrue(lifetime.identify(7, "SAHELYON"));
		assertTrue(lifetime.identify(42, null));
		assertFalse(lifetime.identify(8, "someone"));

		lifetime.recordConversion(7);
		lifetime.recordConversion(7);
		assertTrue(lifetime.isPremium(7));
		assertTrue(lifetime.canConvert(7));
		assertNull(lifetime.premiumExpiration(7));
		assertFalse(lifetime.isPremium(8));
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
