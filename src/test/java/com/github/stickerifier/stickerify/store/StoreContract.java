package com.github.stickerifier.stickerify.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Map;

/**
 * Behaviour every {@link Store} must have, checked against each implementation.
 */
abstract class StoreContract {

	static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.SECONDS);
	static final LocalDate TODAY = LocalDate.ofInstant(NOW, java.time.ZoneOffset.UTC);

	abstract Store store();

	@Test
	void usersAndUsage() {
		var store = store();
		store.touchUser(1, "alice", "Alice", NOW.minus(Duration.ofDays(10)));
		store.touchUser(1, "alice2", "Alice", NOW);
		store.touchUser(2, null, null, NOW);
		store.addUsage(1, TODAY);
		store.addUsage(1, TODAY);
		store.addUsage(2, TODAY.minusDays(1));

		assertEquals(2, store.usage(1, TODAY));
		assertEquals(0, store.usage(2, TODAY));

		var alice = store.user(1).orElseThrow();
		assertEquals("alice2", alice.username());
		assertEquals(2, alice.stickers());
		assertEquals(NOW.minus(Duration.ofDays(10)), alice.firstSeen());
		assertEquals(NOW, alice.lastSeen());
		assertTrue(store.user(3).isEmpty());
		assertEquals(2, store.allUserIds().size());
		assertEquals(2, store.recentUsers(10).size());

		var stats = store.stats(TODAY, NOW);
		assertEquals(2, stats.users());
		assertEquals(1, stats.newWeek());
		assertEquals(1, stats.activeToday());
		assertEquals(2, stats.activeWeek());
		assertEquals(2, stats.stickersToday());
		assertEquals(3, stats.stickersWeek());
		assertEquals(3, stats.stickersTotal());
	}

	@Test
	void premiumGrants() {
		var store = store();
		store.touchUser(1, "alice", null, NOW);
		store.savePremium(1, NOW.plus(Duration.ofDays(30)), Store.Grant.PAYMENT);
		store.savePremium(2, null, Store.Grant.ADMIN);
		store.savePremium(3, NOW.minus(Duration.ofDays(1)), Store.Grant.ADMIN);

		assertEquals(NOW.plus(Duration.ofDays(30)), store.premium(1).orElseThrow().until());
		assertTrue(store.premium(2).orElseThrow().isLifetime());
		assertFalse(store.premium(3).orElseThrow().isActive(NOW));

		var active = store.premiumUsers(NOW);
		assertEquals(2, active.size());
		assertEquals("alice", active.stream().filter(p -> p.userId() == 1).findFirst().orElseThrow().username());

		var stats = store.stats(TODAY, NOW);
		assertEquals(1, stats.premiumActive());
		assertEquals(1, stats.premiumLifetime());

		store.deletePremium(1);
		assertTrue(store.premium(1).isEmpty());
	}

	@Test
	void paymentsAndRefunds() {
		var store = store();
		assertTrue(store.savePayment("a", 1, 100, 30, NOW));
		assertFalse(store.savePayment("a", 1, 100, 30, NOW));
		assertTrue(store.savePayment("b", 2, 150, 365, NOW.minus(Duration.ofDays(40))));

		assertEquals(365, store.refundPayment("b"));
		assertEquals(0, store.refundPayment("b"));
		assertEquals(0, store.refundPayment("missing"));

		var stats = store.stats(TODAY, NOW);
		assertEquals(1, stats.payments());
		assertEquals(1, stats.refunds());
		assertEquals(100, stats.starsTotal());
		assertEquals(100, stats.starsMonth());

		var recent = store.recentPayments(10);
		assertEquals("a", recent.getFirst().chargeId());
		assertEquals(30, recent.getFirst().days());
		assertTrue(recent.get(1).refunded());
	}

	@Test
	void settings() {
		var store = store();
		store.saveSetting("price", "150");
		store.saveSetting("ad", "Hello");
		store.saveSetting("price", "200");
		store.saveSetting("ad", null);

		assertEquals(Map.of("price", "200"), store.settings());
		assertNull(store.settings().get("ad"));
	}
}
